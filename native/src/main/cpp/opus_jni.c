// SPDX-License-Identifier: GPL-3.0-only
// JNI bridge of io.github.pedroprdh.calistonight.stream.OpusEncoder.
#include <jni.h>
#include <stdint.h>
#include <opus_multistream.h>

#define FN(name) Java_io_github_pedroprdh_calistonight_stream_OpusEncoder_##name

JNIEXPORT jlong JNICALL FN(nativeCreate)(JNIEnv *env, jobject self, jint channels, jint streams,
                                         jint coupled, jbyteArray mapping, jint bitrate) {
    (void)self;
    unsigned char map[8];
    if (channels < 1 || channels > 8 || (*env)->GetArrayLength(env, mapping) != channels)
        return 0;
    (*env)->GetByteArrayRegion(env, mapping, 0, channels, (jbyte *)map);

    int error = OPUS_OK;
    OpusMSEncoder *encoder = opus_multistream_encoder_create(
        48000, channels, streams, coupled, map, OPUS_APPLICATION_RESTRICTED_LOWDELAY, &error);
    if (error != OPUS_OK || encoder == NULL)
        return 0;
    opus_multistream_encoder_ctl(encoder, OPUS_SET_BITRATE(bitrate));
    // The client's error correction needs packets of one size.
    opus_multistream_encoder_ctl(encoder, OPUS_SET_VBR(0));
    return (jlong)(intptr_t)encoder;
}

JNIEXPORT jint JNICALL FN(nativeEncode)(JNIEnv *env, jobject self, jlong handle, jshortArray pcm,
                                        jint frame_size, jbyteArray output) {
    (void)self;
    jshort samples[480 * 8]; // 10 ms of 7.1
    jsize count = (*env)->GetArrayLength(env, pcm);
    if (count > (jsize)(sizeof(samples) / sizeof(samples[0])))
        return OPUS_BAD_ARG;
    (*env)->GetShortArrayRegion(env, pcm, 0, count, samples);

    unsigned char packet[1400];
    jsize capacity = (*env)->GetArrayLength(env, output);
    if (capacity > (jsize)sizeof(packet))
        capacity = (jsize)sizeof(packet);
    int length = opus_multistream_encode((OpusMSEncoder *)(intptr_t)handle, samples, frame_size,
                                         packet, capacity);
    if (length > 0)
        (*env)->SetByteArrayRegion(env, output, 0, length, (const jbyte *)packet);
    return length;
}

JNIEXPORT void JNICALL FN(nativeDestroy)(JNIEnv *env, jobject self, jlong handle) {
    (void)env;
    (void)self;
    opus_multistream_encoder_destroy((OpusMSEncoder *)(intptr_t)handle);
}
