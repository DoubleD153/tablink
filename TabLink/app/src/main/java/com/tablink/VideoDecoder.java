package com.tablink;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.util.Log;
import android.view.Surface;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** The tablet has one playback surface. Do not hold a decoder while waiting for USB. */
final class VideoDecoder {
    private static final String AVC = "video/avc";
    private static Direct owner;
    private static MediaCodec active;

    // The first AVC decoder in Android's list can be a different component
    // from the dedicated low latency decoder. Match the negotiated size first.
    private static String preferred(int width,int height) {
        String best=null;
        int score=0;
        for(MediaCodecInfo info:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
            if(info.isEncoder() || !info.isHardwareAccelerated() || info.isAlias())continue;
            try{
                MediaCodecInfo.CodecCapabilities caps=info.getCapabilitiesForType(AVC);
                if(!caps.getVideoCapabilities().areSizeAndRateSupported(width,height,60))continue;
                boolean low=Build.VERSION.SDK_INT>=30 &&
                        caps.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency);
                String name=info.getName();
                boolean dedicated=name.toLowerCase(java.util.Locale.ROOT).contains("low_latency");
                int rank=VideoProfile.decoderRank(low,dedicated);
                if(rank>score){score=rank;best=name;}
            }catch(RuntimeException unavailable){ /* unsupported MIME or codec query */ }
        }
        return best;
    }

    // The operating rate is a decoder resource hint. It doesn't change stream FPS.
    private static int operatingRate(MediaCodec codec,int width,int height) {
        try {
            MediaCodecInfo.VideoCapabilities video=codec.getCodecInfo()
                    .getCapabilitiesForType(AVC).getVideoCapabilities();
            return VideoProfile.operatingRate(video.getSupportedFrameRatesFor(width,height).getUpper());
        } catch (RuntimeException unknown) { return 60; }
    }

    static boolean native60() {return supports60(1920,1200);}
    static boolean supports60(int width,int height) {
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (info.isEncoder() || !info.isHardwareAccelerated()) continue;
            try {
                if (info.getCapabilitiesForType(AVC).getVideoCapabilities()
                        .areSizeAndRateSupported(width,height,60)) return true;
            } catch (IllegalArgumentException unsupported) {
                // This component decodes a different format.
            }
        }
        return false;
    }

    static synchronized void close(Direct session) {
        if (session != owner || active == null) return;
        release(active);
        active = null;
        owner = null;
    }

    private static void release(MediaCodec codec) {
        try { codec.release(); }
        catch (RuntimeException error) { Log.w("TabLink","Decoder cleanup",error); }
    }

    private static String diagnostic(Exception error) {
        if (error instanceof MediaCodec.CodecException) {
            MediaCodec.CodecException codec = (MediaCodec.CodecException) error;
            return codec.getDiagnosticInfo() + " (code " + codec.getErrorCode() + ")";
        }
        return error.toString();
    }

    private static String softwareDecoder(int width,int height) {
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (info.isEncoder() || !info.isSoftwareOnly()) continue;
            try {
                if (info.getCapabilitiesForType(AVC).getVideoCapabilities().isSizeSupported(width,height))
                    return info.getName();
            } catch (IllegalArgumentException unsupported) {
                // Not an AVC decoder.
            }
        }
        return null;
    }

    static synchronized MediaCodec open(Direct session, Surface surface, int width, int height,
            BooleanSupplier current, boolean conservative, DecodeStats stats) throws IOException, InterruptedException {
        if (!current.getAsBoolean()) throw new IOException("Connection closed");
        if (active != null) close(owner);
        StringBuilder errors = new StringBuilder(width + " × " + height + " AVC");
        String fast=conservative?null:preferred(width,height);
        // First try hardware with low-delay options, then preserve all previous fallbacks.
        for (int attempt = fast==null?0:-1; attempt < (conservative ? 3 : 4); attempt++) {
            if (attempt == 1) Thread.sleep(300);
            if (!current.getAsBoolean() || !surface.isValid()) throw new IOException("Display surface closed");
            boolean software = attempt == (conservative ? 2 : 3);
            String name = software ? softwareDecoder(width,height) : attempt<0 ? fast : null;
            if (software && name == null) break;
            MediaCodec codec = null;
            String step = "create";
            try {
                codec = name == null ? MediaCodec.createDecoderByType(AVC) : MediaCodec.createByCodecName(name);
                name = codec.getName();
                MediaFormat format = MediaFormat.createVideoFormat(AVC,width,height);
                // Fallback hints for decoders which don't pick up the AVC VUI.
                // Never expand levels again in the shader. SurfaceTexture supplies RGB.
                String mode="Standard";
                if (attempt <= 0 && !conservative) {
                    format.setInteger(MediaFormat.KEY_COLOR_STANDARD,MediaFormat.COLOR_STANDARD_BT709);
                    format.setInteger(MediaFormat.KEY_COLOR_TRANSFER,MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
                    format.setInteger(MediaFormat.KEY_COLOR_RANGE,MediaFormat.COLOR_RANGE_LIMITED);
                }
                if (attempt < 2 && !conservative) {
                    step = "options";
                    format.setInteger(MediaFormat.KEY_PRIORITY,0);
                    if (attempt <= 0) {
                        format.setInteger(MediaFormat.KEY_OPERATING_RATE,
                                attempt<0?operatingRate(codec,width,height):60);
                        String hint = "vendor.qti-ext-dec-low-latency.enable";
                        if(Build.VERSION.SDK_INT>=31) {
                            java.util.List<String> keys=codec.getSupportedVendorParameters();
                            if(keys.contains(hint)){
                                format.setInteger(hint,1);
                                mode="Qualcomm low latency requested";
                            }
                            // Host always encodes without B frames. No presentation
                            // reordering is necessary for this stream.
                            String order="vendor.qti-ext-dec-picture-order.enable";
                            if(attempt<0 && keys.contains(order)){
                                format.setInteger(order,1);
                                mode="Decode order requested";
                            }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 30 && (attempt<0 || codec.getCodecInfo().getCapabilitiesForType(AVC)
                            .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency))){
                        format.setInteger(MediaFormat.KEY_LOW_LATENCY,1);
                        mode="Low latency requested";
                    }
                }
                step = "configure";
                codec.configure(format,surface,null,0);
                step = "start";
                codec.start();
                if(attempt<0 && Build.VERSION.SDK_INT>=30){
                    // Some drivers expose low latency as a runtime parameter. Keep
                    // configure-time settings if this optional update is rejected.
                    try{
                        android.os.Bundle hints=new android.os.Bundle();
                        hints.putInt(MediaCodec.PARAMETER_KEY_LOW_LATENCY,1);
                        codec.setParameters(hints);
                    }catch(RuntimeException rejected){
                        Log.i("TabLink","Runtime low latency request unavailable");
                    }
                }
                stats.mode=software?"Software fallback":mode;
                active = codec;
                owner = session;
                return codec;
            } catch (IOException | RuntimeException error) {
                if (codec != null) release(codec);
                errors.append("\n").append(name == null ? "AVC" : name).append(" • ")
                        .append(step).append(" • ").append(diagnostic(error));
            }
        }
        throw new IOException(errors.toString());
    }
}
