package com.better.heybox;

import android.media.MediaCodec;
import android.media.MediaExtractor;

/** Extractor and codec flags share only some numeric values. */
final class MediaSampleFlags {
    private MediaSampleFlags() { }
    static int toCodecFlags(int sampleFlags) {
        if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
            throw new IllegalArgumentException("Encrypted samples cannot be remuxed");
        }
        int flags = 0;
        if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) flags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
        if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) flags |= MediaCodec.BUFFER_FLAG_PARTIAL_FRAME;
        return flags;
    }
}
