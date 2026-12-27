package com.tablink;
import android.media.*;
import android.content.Context;
import android.media.projection.MediaProjection;
import android.os.Process;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.function.Consumer;

// Only playback captured by MediaProjection. No microphone audio source.
final class SoundPipe implements AutoCloseable {
    private static final int RATE=48000, PCM=AudioFormat.ENCODING_PCM_16BIT;
    private final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(3);
    private volatile boolean closed;
    private Thread worker;
    private final Consumer<String> report;
    SoundPipe(Consumer<String> report){this.report=report;}
    void offer(byte[] bytes){
        if(!closed&&!queue.offer(bytes)){queue.poll();queue.offer(bytes);}
    }
    byte[] poll(){return queue.poll();}
    private void start(Runnable task){
        worker=new Thread(()->{
            try{
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
                task.run();
            }catch(RuntimeException e){
                if(!closed)report.accept("Audio unavailable • "+e.getClass().getSimpleName());
            }finally{closed=true;}
        },"TabLink-audio");
        worker.start();
    }
    private static AudioFormat format(int mask){
        return new AudioFormat.Builder().setEncoding(PCM).setSampleRate(RATE).setChannelMask(mask).build();
    }
    void capture(MediaProjection projection){
        start(()->{
            int mask=AudioFormat.CHANNEL_IN_STEREO;
            AudioPlaybackCaptureConfiguration config=new AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
            AudioRecord record;
            try{
                record=new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(format(mask))
                .setBufferSizeInBytes(Math.max(4*Wire.PCM_BYTES,AudioRecord.getMinBufferSize(RATE,mask,PCM))).build();
            }catch(IllegalArgumentException|UnsupportedOperationException e){
                mask=AudioFormat.CHANNEL_IN_MONO;
                record=new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config)
                  .setAudioFormat(format(mask)).setBufferSizeInBytes(Math.max(4*Wire.PCM_BYTES,AudioRecord.getMinBufferSize(RATE,mask,PCM))).build();
            }
            try{
                record.startRecording();
                if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException();
                while(!closed){
                    byte[] chunk=new byte[Wire.PCM_BYTES];
                    int offset=0;
                    int target=mask==AudioFormat.CHANNEL_IN_MONO?chunk.length/2:chunk.length;
                    while(!closed&&offset<target){
                        int n=record.read(chunk,offset,target-offset,AudioRecord.READ_BLOCKING);
                        if(n<=0)throw new IllegalStateException("Playback capture failed");
                        offset+=n;
                    }
                    if(target<chunk.length)for(int i=target-2;i>=0;i-=2){
                        byte low=chunk[i],high=chunk[i+1];
                        chunk[2*i]=chunk[2*i+2]=low;
                        chunk[2*i+1]=chunk[2*i+3]=high;
                    }
                    if(!closed)offer(chunk);
                }
            }finally{record.release();}
        });
    }
    void play(Context context,boolean speaker){
        start(()->{
            int mask=AudioFormat.CHANNEL_OUT_STEREO;
            AudioTrack track=new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(format(mask)).setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(Math.max(2*Wire.PCM_BYTES,AudioTrack.getMinBufferSize(RATE,mask,PCM))).build();
            try{
                AudioManager manager=context.getSystemService(AudioManager.class);
                if(speaker)for(AudioDeviceInfo output:manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
                    if(output.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){
                        track.setPreferredDevice(output);break;
                    }
                }
                track.play();
                while(!closed){
                    byte[] chunk;
                    try{chunk=queue.take();}catch(InterruptedException done){return;}
                    int offset=0;
                    while(!closed&&offset<chunk.length){
                        int n=track.write(chunk,offset,chunk.length-offset,AudioTrack.WRITE_BLOCKING);
                        if(n<=0)throw new IllegalStateException("Playback failed");
                        offset+=n;
                    }
                }
            }finally{track.release();}
        });
    }
    @Override public void close(){
        closed=true;
        if(worker!=null)worker.interrupt();
        queue.clear();
    }
}
