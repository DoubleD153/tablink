package com.tablink;

import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.*;
import android.view.Surface;
import java.nio.*;
import java.util.concurrent.*;
import static android.opengl.GLES20.*;
import static android.opengl.EGL14.*;

// One pass over the newest external texture. No CPU frame copies or readback.
final class Upscale implements AutoCloseable {
    private static final int TEX=GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
    private static final String VS=
        "attribute vec2 pos; uniform mat4 transform; uniform vec2 scale; varying vec2 uv;"+
        "void main(){gl_Position=vec4(pos*scale,0.,1.);uv=(transform*vec4(pos*.5+.5,0.,1.)).xy;}";
    private static final String FS=
        "#extension GL_OES_EGL_image_external : require\n"+
        "precision highp float; varying vec2 uv;uniform samplerExternalOES img;uniform vec2 stepUV;"+
        "void main(){vec2 x=vec2(stepUV.x,0.);vec2 y=vec2(0.,stepUV.y);"+
        "vec3 c=texture2D(img,uv).rgb;vec3 a=texture2D(img,uv-x).rgb;"+
        "vec3 b=texture2D(img,uv+x).rgb;vec3 d=texture2D(img,uv-y).rgb;vec3 e=texture2D(img,uv+y).rgb;"+
        "vec3 lo=min(min(a,b),min(d,e));vec3 hi=max(max(a,b),max(d,e));"+
        "vec3 diff=c-(a+b+d+e)*.25;vec3 strength=.65/(1.+3.*(hi-lo));"+
        "gl_FragColor=vec4(clamp(c+strength*diff,min(lo,c)-.018,max(hi,c)+.018),1.);}";
    private final HandlerThread thread=new HandlerThread("TabLink-scale",android.os.Process.THREAD_PRIORITY_DISPLAY);
    private final Handler h;
    private EGLDisplay display=EGL_NO_DISPLAY;
    private EGLContext ctx=EGL_NO_CONTEXT;
    private EGLSurface window=EGL_NO_SURFACE;
    private SurfaceTexture texture;
    private Surface input;
    private int matrix,scale;
    private final float[] transform=new float[16];
    private final FloatBuffer vertices=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private boolean haveFrame;
    private volatile boolean closed;
    private volatile float[] factors={1,1};
    private int vw,vh;
    volatile Runnable failed;
    Upscale(){thread.start();h=new Handler(thread.getLooper());}
    Surface start(Surface output,int width,int height)throws Exception{
        FutureTask<Surface> f=new FutureTask<>(()->init(output,width,height));
        h.post(f);return f.get(4,TimeUnit.SECONDS);
    }
    private int shader(int kind,String code){
        int id=glCreateShader(kind);glShaderSource(id,code);glCompileShader(id);
        int[] ok=new int[1];glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0)throw new IllegalStateException(glGetShaderInfoLog(id));
        return id;
    }
    private Surface init(Surface target,int w,int height){
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        int[] n=new int[1];EGLConfig[] cfg=new EGLConfig[1];
        int[] attrs={EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_SURFACE_TYPE,EGL_WINDOW_BIT,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE};
        if(!eglInitialize(display,null,0,null,0)||!eglChooseConfig(display,attrs,0,cfg,0,1,n,0)||n[0]==0)
            throw new IllegalStateException("EGL configuration");
        ctx=eglCreateContext(display,cfg[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
        window=eglCreateWindowSurface(display,cfg[0],target,new int[]{EGL_NONE},0);
        if(!eglMakeCurrent(display,window,window,ctx))throw new IllegalStateException("EGL surface");
        int p=glCreateProgram();
        glAttachShader(p,shader(GL_VERTEX_SHADER,VS));glAttachShader(p,shader(GL_FRAGMENT_SHADER,FS));
        glLinkProgram(p);glGetProgramiv(p,GL_LINK_STATUS,n,0);
        if(n[0]==0)throw new IllegalStateException(glGetProgramInfoLog(p));
        glUseProgram(p);
        vertices.put(new float[]{-1,-1,1,-1,-1,1,1,1}).rewind();
        int attr=glGetAttribLocation(p,"pos");
        glEnableVertexAttribArray(attr);glVertexAttribPointer(attr,2,GL_FLOAT,false,0,vertices);
        scale=glGetUniformLocation(p,"scale");matrix=glGetUniformLocation(p,"transform");
        glUniform2f(glGetUniformLocation(p,"stepUV"),1f/w,1f/height);
        glGenTextures(1,n,0);glBindTexture(TEX,n[0]);
        glTexParameteri(TEX,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(TEX,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(TEX,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(TEX,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        texture=new SurfaceTexture(n[0]);texture.setDefaultBufferSize(w,height);
        texture.setOnFrameAvailableListener(t->draw(true),h);
        input=new Surface(texture);return input;
    }
    void resize(int w,int height,float[] f){
        factors=f;h.post(()->{vw=w;vh=height;if(haveFrame)draw(false);});
    }
    private void draw(boolean next){
        if(closed)return;
        try{
            if(next){texture.updateTexImage();texture.getTransformMatrix(transform);haveFrame=true;}
            if(vw<1||vh<1)return;
            float[] f=factors;
            glViewport(0,0,vw,vh);glClear(GL_COLOR_BUFFER_BIT);
            glUniform2f(scale,f[0],f[1]);glUniformMatrix4fv(matrix,1,false,transform,0);
            glDrawArrays(GL_TRIANGLE_STRIP,0,4);
            if(!eglSwapBuffers(display,window))throw new IllegalStateException("Display lost");
        }catch(RuntimeException e){if(!closed&&failed!=null)failed.run();}
    }
    public void close(){
        closed=true;
        h.post(()->{
            if(input!=null)input.release();
            if(texture!=null)texture.release();
            if(display!=EGL_NO_DISPLAY){
                eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
                if(window!=EGL_NO_SURFACE)eglDestroySurface(display,window);
                if(ctx!=EGL_NO_CONTEXT)eglDestroyContext(display,ctx);
                eglTerminate(display);
            }
            thread.quitSafely();
        });
        try{thread.join(600);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
