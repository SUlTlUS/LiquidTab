package com.better.heybox;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaSampleFlagsTest {
    @Test public void extractorFlagsAreTranslatedIntoCodecFlags() {
        assertEquals(0, MediaSampleFlags.toCodecFlags(0));
        assertEquals(MediaCodec.BUFFER_FLAG_KEY_FRAME,
                MediaSampleFlags.toCodecFlags(MediaExtractor.SAMPLE_FLAG_SYNC));
        assertEquals(MediaCodec.BUFFER_FLAG_PARTIAL_FRAME,
                MediaSampleFlags.toCodecFlags(MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME));
        assertEquals(MediaCodec.BUFFER_FLAG_KEY_FRAME | MediaCodec.BUFFER_FLAG_PARTIAL_FRAME,
                MediaSampleFlags.toCodecFlags(MediaExtractor.SAMPLE_FLAG_SYNC | MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME));
    }
    @Test(expected = IllegalArgumentException.class) public void encryptedSamplesRetainTheOriginalFile() {
        MediaSampleFlags.toCodecFlags(MediaExtractor.SAMPLE_FLAG_ENCRYPTED);
    }
}
