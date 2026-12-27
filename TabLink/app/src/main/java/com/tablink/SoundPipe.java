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
    private final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(5);
    private volatile boolean closed;
    private volatile boolean preferSpeaker;
    private volatile String route="Waiting for tablet playback";
    void preferSpeaker(boolean prefer){preferSpeaker=prefer;}
    String route(){return route;}
    boolean stopped(){return closed;}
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
                if(!closed)report.accept("Audio unavailable • "+e.getClass().getSimpleName()
                        +(e.getMessage()==null?"":" • "+e.getMessage()));
            }finally{closed=true;}
        },"TabLink-audio");
        worker.start();
    }
    private static AudioFormat format(int mask){
        return new AudioFormat.Builder().setEncoding(PCM).setSampleRate(RATE).setChannelMask(mask).build();
    }
    private AudioRecord recorder(AudioPlaybackCaptureConfiguration config,int mask){
        AudioRecord record=new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(format(mask))
                .setBufferSizeInBytes(Math.max(6*Wire.PCM_BYTES,AudioRecord.getMinBufferSize(RATE,mask,PCM))).build();
        try{
            record.startRecording();
            if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)
                throw new IllegalStateException("Playback capture did not start");
            return record;
        }catch(RuntimeException error){
            record.release();
            throw error;
        }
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
                record=recorder(config,mask);
            }catch(IllegalArgumentException|UnsupportedOperationException|IllegalStateException e){
                mask=AudioFormat.CHANNEL_IN_MONO;
                record=recorder(config,mask);
            }
            try{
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
    private AudioTrack player(boolean lowLatency){
        int mask=AudioFormat.CHANNEL_OUT_STEREO;
        AudioTrack track=new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(format(mask)).setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(lowLatency?AudioTrack.PERFORMANCE_MODE_LOW_LATENCY:AudioTrack.PERFORMANCE_MODE_NONE)
                .setBufferSizeInBytes(Math.max(3*Wire.PCM_BYTES,AudioTrack.getMinBufferSize(RATE,mask,PCM))).build();
        try{
            track.play();
            return track;
        }catch(RuntimeException error){
            track.release();
            throw error;
        }
    }
    void play(Context context,boolean speaker){
        preferSpeaker=speaker;
        start(()->{
            AudioTrack track;
            try{track=player(true);}
            catch(IllegalArgumentException|UnsupportedOperationException|IllegalStateException failed){
                track=player(false);
            }
            try{
                AudioManager manager=context.getSystemService(AudioManager.class);
                Boolean applied=null;
                int blocks=0;
                while(!closed){
                    byte[] chunk;
                    try{chunk=queue.take();}catch(InterruptedException done){return;}
                    boolean prefer=preferSpeaker;
                    if(applied==null || applied!=prefer){
                        AudioDeviceInfo target=null;
                        if(prefer)for(AudioDeviceInfo output:manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
                            if(output.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){target=output;break;}
                        }
                        track.setPreferredDevice(target);
                        applied=prefer;
                        blocks=0;
                    }
                    int offset=0;
                    while(!closed&&offset<chunk.length){
                        int n=track.write(chunk,offset,chunk.length-offset,AudioTrack.WRITE_BLOCKING);
                        if(n<=0)throw new IllegalStateException("Playback failed");
                        offset+=n;
                    }
                    if(blocks++%50==0){
                        AudioDeviceInfo device=track.getRoutedDevice();
                        String output=device==null?"System output":device.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                                ?"Tablet speakers":device.getProductName().toString();
                        route=output+" • media volume "+manager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                +"/"+manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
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
