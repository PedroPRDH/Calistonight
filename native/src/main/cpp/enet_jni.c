// SPDX-License-Identifier: GPL-3.0-only
//
// Thin JNI bridge over ENet for the Moonlight control stream; the protocol lives in Kotlin
// (EnetHost.kt and StreamServer.kt). Adapted from enet_jni.c of moonlight-host-android
// (c) Rasul Nurmamedow, GPL-3.0.
//
// An ENet host is not thread safe: the Kotlin side calls it from a single thread.

#include <jni.h>
#include <netdb.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <enet/enet.h>

#define ENET_JNI(name) Java_io_github_pedroprdh_calistonight_stream_EnetHost_##name

static pthread_once_t enetOnce = PTHREAD_ONCE_INIT;
static int enetReady = 0;

static void initializeEnet(void) {
    enetReady = enet_initialize() == 0;
}

static ENetHost* createHost(const char* bindAddress, int port, int peers) {
    ENetAddress address;

    memset(&address, 0, sizeof(address));
    if (enet_address_set_host(&address, bindAddress) != 0) {
        return NULL;
    }
    enet_address_set_port(&address, (enet_uint16)port);
    return enet_host_create(address.address.ss_family, &address, (size_t)peers, 0, 0, 0);
}

JNIEXPORT jlong JNICALL ENET_JNI(nativeCreate)(JNIEnv* env, jobject self, jint port, jint peers) {
    ENetHost* host;

    pthread_once(&enetOnce, initializeEnet);
    if (!enetReady) {
        return 0;
    }

    // A dual-stack socket if the system has IPv6, plain IPv4 otherwise.
    host = createHost("::", port, peers);
    if (host == NULL) {
        host = createHost("0.0.0.0", port, peers);
    }
    if (host != NULL) {
        // Control messages are tiny: do not let a peer make us buffer megabytes.
        host->maximumPacketSize = 64 * 1024;
        host->maximumWaitingData = 1024 * 1024;
    }
    return (jlong)(intptr_t)host;
}

// Returns the event type (0 none, 1 connect, 2 disconnect, 3 receive) or -1 on error.
// info[0] is the peer handle; info[1] the connect data, or the length copied into buffer.
JNIEXPORT jint JNICALL ENET_JNI(nativeService)(JNIEnv* env, jobject self, jlong handle,
                                               jint timeoutMs, jbyteArray buffer, jlongArray info) {
    ENetHost* host = (ENetHost*)(intptr_t)handle;
    ENetEvent event;
    jlong out[2];
    int result;

    result = enet_host_service(host, &event, (enet_uint32)timeoutMs);
    if (result <= 0) {
        return result;
    }

    out[0] = (jlong)(intptr_t)event.peer;
    if (event.type == ENET_EVENT_TYPE_RECEIVE) {
        jsize capacity = (*env)->GetArrayLength(env, buffer);
        // An oversized message is reported as empty rather than truncated.
        jsize length = event.packet->dataLength <= (size_t)capacity ? (jsize)event.packet->dataLength : 0;
        (*env)->SetByteArrayRegion(env, buffer, 0, length, (const jbyte*)event.packet->data);
        out[1] = length;
        enet_packet_destroy(event.packet);
    }
    else {
        out[1] = (jlong)event.data;
    }
    (*env)->SetLongArrayRegion(env, info, 0, 2, out);
    return (jint)event.type;
}

JNIEXPORT jboolean JNICALL ENET_JNI(nativeSend)(JNIEnv* env, jobject self, jlong handle,
                                                jlong peerHandle, jbyteArray data) {
    ENetHost* host = (ENetHost*)(intptr_t)handle;
    ENetPeer* peer = (ENetPeer*)(intptr_t)peerHandle;
    jsize length = (*env)->GetArrayLength(env, data);
    ENetPacket* packet = enet_packet_create(NULL, (size_t)length, ENET_PACKET_FLAG_RELIABLE);

    if (packet == NULL) {
        return JNI_FALSE;
    }
    (*env)->GetByteArrayRegion(env, data, 0, length, (jbyte*)packet->data);
    if (enet_peer_send(peer, 0, packet) != 0) {
        enet_packet_destroy(packet);
        return JNI_FALSE;
    }
    enet_host_flush(host);
    return JNI_TRUE;
}

// Disconnects after the queued reliable messages have been delivered.
JNIEXPORT void JNICALL ENET_JNI(nativeDisconnect)(JNIEnv* env, jobject self, jlong handle, jlong peerHandle) {
    enet_peer_disconnect_later((ENetPeer*)(intptr_t)peerHandle, 0);
    enet_host_flush((ENetHost*)(intptr_t)handle);
}

JNIEXPORT jstring JNICALL ENET_JNI(nativePeerAddress)(JNIEnv* env, jobject self, jlong peerHandle) {
    ENetPeer* peer = (ENetPeer*)(intptr_t)peerHandle;
    char name[NI_MAXHOST];

    if (getnameinfo((struct sockaddr*)&peer->address.address, peer->address.addressLength,
                    name, sizeof(name), NULL, 0, NI_NUMERICHOST) != 0) {
        return NULL;
    }
    return (*env)->NewStringUTF(env, name);
}

JNIEXPORT void JNICALL ENET_JNI(nativeDestroy)(JNIEnv* env, jobject self, jlong handle) {
    ENetHost* host = (ENetHost*)(intptr_t)handle;
    size_t i;

    for (i = 0; i < host->peerCount; i++) {
        if (host->peers[i].state != ENET_PEER_STATE_DISCONNECTED) {
            enet_peer_disconnect_now(&host->peers[i], 0);
        }
    }
    enet_host_flush(host);
    enet_host_destroy(host);
}
