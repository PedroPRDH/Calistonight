// SPDX-License-Identifier: GPL-3.0-only
//
// A headless Moonlight: drives the official client library (moonlight-common-c) against a
// running host. Pairs, and optionally streams and dumps the received video frames.
//
// Usage: moonlight_client HTTP_PORT HTTPS_PORT PIN rsa|ec ok|wrong-pin [FRAME_COUNT FRAME_FILE]

#include <opus/opus_multistream.h>
#include <curl/curl.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "Limelight-internal.h"

#define APP_ID_QUERY "uniqueid=0123456789ABCDEF"

typedef struct {
    uint8_t* data;
    size_t length;
} Body;

typedef struct {
    int httpPort;
    int httpsPort;
    const CLIENT_KEYPAIR* client;
    char* serverCertPem;
} Host;

static size_t appendBody(char* chunk, size_t size, size_t count, void* context) {
    Body* body = context;
    size_t added = size * count;
    uint8_t* grown = realloc(body->data, body->length + added + 1);

    if (grown == NULL) {
        return 0;
    }

    memcpy(grown + body->length, chunk, added);
    body->data = grown;
    body->length += added;
    body->data[body->length] = 0;
    return added;
}

static void setPemBlob(CURL* curl, CURLoption option, const char* pem) {
    struct curl_blob blob = { (void*)pem, strlen(pem), CURL_BLOB_COPY };
    curl_easy_setopt(curl, option, &blob);
}

// Returns false on any transport error. TLS requests present the client certificate and
// only accept the host certificate that was handed out during pairing.
static bool sendRequest(const char* url, bool useHttps, const char* serverCertPem,
                        const CLIENT_KEYPAIR* client, long timeoutMs, Body* body) {
    CURL* curl = curl_easy_init();
    CURLcode result;

    if (curl == NULL) {
        return false;
    }

    curl_easy_setopt(curl, CURLOPT_URL, url);
    curl_easy_setopt(curl, CURLOPT_WRITEFUNCTION, appendBody);
    curl_easy_setopt(curl, CURLOPT_WRITEDATA, body);
    curl_easy_setopt(curl, CURLOPT_TIMEOUT_MS, timeoutMs);
    curl_easy_setopt(curl, CURLOPT_NOPROXY, "*");

    if (useHttps) {
        setPemBlob(curl, CURLOPT_SSLCERT_BLOB, client->clientCertPem);
        setPemBlob(curl, CURLOPT_SSLKEY_BLOB, client->clientKeyPem);
        setPemBlob(curl, CURLOPT_CAINFO_BLOB, serverCertPem);
        curl_easy_setopt(curl, CURLOPT_SSL_VERIFYPEER, 1L);
        curl_easy_setopt(curl, CURLOPT_SSL_VERIFYHOST, 0L);
    }

    result = curl_easy_perform(curl);
    if (result != CURLE_OK) {
        fprintf(stderr, "request failed: %s (%s)\n", curl_easy_strerror(result), url);
    }

    curl_easy_cleanup(curl);
    return result == CURLE_OK;
}

// HTTPS GET as the paired (or a foreign) client. The body must be freed by the caller.
static char* getHttps(const Host* host, const CLIENT_KEYPAIR* client, const char* pathAndQuery) {
    Body body = { NULL, 0 };
    char url[1024];

    snprintf(url, sizeof(url), "https://127.0.0.1:%d%s", host->httpsPort, pathAndQuery);
    if (!sendRequest(url, true, host->serverCertPem, client, 10000L, &body)) {
        free(body.data);
        return NULL;
    }
    return (char*)body.data;
}

static bool responseContains(const Host* host, const CLIENT_KEYPAIR* client,
                             const char* pathAndQuery, const char* needle) {
    char* body = getHttps(host, client, pathAndQuery);
    bool found = body != NULL && strstr(body, needle) != NULL;

    if (!found) {
        fprintf(stderr, "expected %s from %s, got: %s\n", needle, pathAndQuery, body != NULL ? body : "nothing");
    }
    free(body);
    return found;
}

// Runs the pairing state machine to completion. On success host->serverCertPem is set.
static int pair(Host* host, const char* pin) {
    PAIRING_CONFIG config;
    PPAIRING_CONTEXT context;
    Body body = { NULL, 0 };
    int status;

    memset(&config, 0, sizeof(config));
    config.pin = pin;
    config.clientCertPem = host->client->clientCertPem;
    config.clientKeyPem = host->client->clientKeyPem;
    config.clientDeviceName = "interop-test";

    context = LiAllocatePairingContext(&config);
    if (context == NULL) {
        return LI_PS_FAILED;
    }

    for (;;) {
        PHTTP_REQUEST_DATA request = NULL;
        char url[16384];
        Body response = { NULL, 0 };

        status = LiNextPairingStep(context, &request, body.data, body.length);
        free(body.data);
        body.data = NULL;
        body.length = 0;

        if (status != LI_PS_SEND_REQ) {
            break;
        }

        printf("  -> %s %s\n", request->useHttps ? "https" : "http", request->path);
        if (request->useHttps && request->unverifiedCertPem != NULL) {
            free(host->serverCertPem);
            host->serverCertPem = strdup(request->unverifiedCertPem);
        }

        snprintf(url, sizeof(url), "%s://127.0.0.1:%d%s%s%s",
                 request->useHttps ? "https" : "http",
                 request->useHttps ? host->httpsPort : host->httpPort,
                 request->path,
                 request->query != NULL ? "?" : "",
                 request->query != NULL ? request->query : "");

        // A timeout of 0 means "wait for the PIN"; keep the test bounded anyway.
        if (sendRequest(url, request->useHttps, request->unverifiedCertPem, host->client,
                        request->timeoutMs != 0 ? (long)request->timeoutMs : 30000L, &response)) {
            body = response;
        }
        else {
            free(response.data);
        }

        LiFreeHttpRequestData(request);
    }

    LiFreePairingContext(context);
    return status;
}

// ---- Streaming ----

static FILE* frameFile;
static atomic_int receivedFrames;
static atomic_int receivedKeyFrames;
static atomic_int terminated;
static atomic_int terminationError;

static void writeU32(uint32_t value) {
    uint8_t bytes[4] = { value >> 24, value >> 16, value >> 8, value };
    fwrite(bytes, 1, sizeof(bytes), frameFile);
}

static atomic_int videoFormat;

static int videoSetup(int format, int width, int height, int redrawRate, void* context, int drFlags) {
    atomic_store(&videoFormat, format);
    return 0;
}

static int submitDecodeUnit(PDECODE_UNIT unit) {
    PLENTRY entry;

    writeU32((uint32_t)unit->frameNumber);
    writeU32((uint32_t)unit->fullLength);
    for (entry = unit->bufferList; entry != NULL; entry = entry->next) {
        fwrite(entry->data, 1, (size_t)entry->length, frameFile);
    }
    if (unit->frameType == FRAME_TYPE_IDR) {
        atomic_fetch_add(&receivedKeyFrames, 1);
    }
    atomic_fetch_add(&receivedFrames, 1);
    return DR_OK;
}

// ---- Audio ----

static FILE* audioFile;
static OpusMSDecoder* audioDecoder;
static int audioChannels;
static int audioSamples;
static atomic_int audioDecoded;
static atomic_int audioLost;
static atomic_int audioErrors;

static int audioInit(int audioConfiguration, const POPUS_MULTISTREAM_CONFIGURATION opus, void* context, int flags) {
    int error = OPUS_OK;

    (void)audioConfiguration;
    (void)context;
    (void)flags;
    audioChannels = opus->channelCount;
    audioSamples = opus->samplesPerFrame;
    audioDecoder = opus_multistream_decoder_create(opus->sampleRate, opus->channelCount, opus->streams,
                                                   opus->coupledStreams, opus->mapping, &error);
    printf("  audio: %d channels, %d streams, %d samples per packet\n",
           opus->channelCount, opus->streams, opus->samplesPerFrame);
    return error == OPUS_OK ? 0 : -1;
}

static void audioPlay(char* data, int length) {
    static opus_int16 pcm[5760 * 8];
    int samples;

    if (data == NULL) {
        atomic_fetch_add(&audioLost, 1);
    }
    samples = opus_multistream_decode(audioDecoder, (const unsigned char*)data, length, pcm, audioSamples, 0);
    if (samples != audioSamples) {
        atomic_fetch_add(&audioErrors, 1);
        return;
    }
    fwrite(pcm, sizeof(pcm[0]), (size_t)(samples * audioChannels), audioFile);
    atomic_fetch_add(&audioDecoded, 1);
}

static void stageFailed(int stage, int errorCode) {
    fprintf(stderr, "stage '%s' failed: %d\n", LiGetStageName(stage), errorCode);
}

static void connectionTerminated(int errorCode) {
    atomic_store(&terminationError, errorCode);
    atomic_store(&terminated, 1);
}

static void logMessage(const char* format, ...) {
    va_list args;

    va_start(args, format);
    printf("  [client] ");
    vprintf(format, args);
    va_end(args);
}

static bool waitFor(atomic_int* value, int target, int seconds) {
    int i;

    for (i = 0; i < seconds * 100 && atomic_load(value) < target; i++) {
        usleep(10000);
    }
    return atomic_load(value) >= target;
}

/* One of each kind of input; check_input.py knows what the host should have read. */
static void sendInput(void) {
    LiSendMouseMoveEvent(5, -3);
    usleep(20000);
    LiSendMousePositionEvent(100, 200, 1280, 720);
    usleep(20000);
    LiSendMouseButtonEvent(BUTTON_ACTION_PRESS, BUTTON_RIGHT);
    LiSendMouseButtonEvent(BUTTON_ACTION_RELEASE, BUTTON_RIGHT);
    LiSendScrollEvent(1);
    usleep(20000);
    LiSendHScrollEvent(-1);
    usleep(20000);
    LiSendKeyboardEvent((short)(0x8000 | 0x41), KEY_ACTION_DOWN, MODIFIER_SHIFT);
    LiSendKeyboardEvent((short)(0x8000 | 0x41), KEY_ACTION_UP, 0);
    usleep(20000);
    LiSendUtf8TextEvent("hola", 4);
    usleep(20000);
    LiSendTouchEvent(LI_TOUCH_EVENT_DOWN, 7, 0.25f, 0.5f, 1.0f, 0, 0, LI_ROT_UNKNOWN);
    LiSendTouchEvent(LI_TOUCH_EVENT_UP, 7, 0.25f, 0.5f, 0.0f, 0, 0, LI_ROT_UNKNOWN);
    usleep(20000);
    LiSendMultiControllerEvent(0, 1, A_FLAG | UP_FLAG, 255, 10, 32767, -32768, 100, -100);
    usleep(300000);
}

static bool stream(const Host* host, int frameCount, const char* audioMode) {
    static const unsigned char key[16] = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16 };
    static char sessionUrl[256];
    SERVER_INFORMATION server;
    STREAM_CONFIGURATION config;
    CONNECTION_LISTENER_CALLBACKS listener;
    DECODER_RENDERER_CALLBACKS decoder;
    AUDIO_RENDERER_CALLBACKS audio;
    bool surround = strcmp(audioMode, "surround") == 0;
    char* body;
    char* start;
    char* end;
    bool passed = false;

    body = getHttps(host, host->client,
                    "/launch?" APP_ID_QUERY "&appid=1&mode=1280x720x60&localAudioPlayMode=0"
                    "&rikey=0102030405060708090a0b0c0d0e0f10&rikeyid=305419896");
    start = body != NULL ? strstr(body, "<sessionUrl0>") : NULL;
    end = start != NULL ? strstr(start, "</sessionUrl0>") : NULL;
    if (end == NULL) {
        fprintf(stderr, "launch failed: %s\n", body != NULL ? body : "no response");
        free(body);
        return false;
    }
    start += strlen("<sessionUrl0>");
    snprintf(sessionUrl, sizeof(sessionUrl), "%.*s", (int)(end - start), start);
    free(body);
    printf("  launched: %s\n", sessionUrl);

    if (!responseContains(host, host->client, "/serverinfo", "<currentgame>1</currentgame>")) {
        return false;
    }

    LiInitializeServerInformation(&server);
    server.address = "127.0.0.1";
    server.serverInfoAppVersion = "7.1.431.-1";
    server.serverInfoGfeVersion = "3.23.0.74";
    server.rtspSessionUrl = sessionUrl;
    // As the real client does, take what the host says it can encode.
    body = getHttps(host, host->client, "/serverinfo?" APP_ID_QUERY);
    start = body != NULL ? strstr(body, "<ServerCodecModeSupport>") : NULL;
    server.serverCodecModeSupport = start != NULL ? atoi(start + strlen("<ServerCodecModeSupport>")) : 0;
    free(body);
    if (server.serverCodecModeSupport == 0) {
        fprintf(stderr, "the host does not say which codecs it has\n");
        return false;
    }

    LiInitializeStreamConfiguration(&config);
    config.width = 1280;
    config.height = 720;
    config.fps = 60;
    config.bitrate = 20000;
    config.packetSize = 1024;
    config.streamingRemotely = STREAM_CFG_LOCAL;
    config.audioConfiguration = surround ? AUDIO_CONFIGURATION_51_SURROUND : AUDIO_CONFIGURATION_STEREO;
    bool hevc = strcmp(audioMode, "hevc") == 0;
    config.supportedVideoFormats = hevc ? VIDEO_FORMAT_H264 | VIDEO_FORMAT_H265 : VIDEO_FORMAT_H264;
    config.encryptionFlags = strcmp(audioMode, "encrypted") == 0 ? ENCFLG_AUDIO : ENCFLG_NONE;
    memcpy(config.remoteInputAesKey, key, sizeof(key));
    config.remoteInputAesIv[0] = 0x12;
    config.remoteInputAesIv[1] = 0x34;
    config.remoteInputAesIv[2] = 0x56;
    config.remoteInputAesIv[3] = 0x78;

    LiInitializeConnectionCallbacks(&listener);
    listener.stageFailed = stageFailed;
    listener.connectionTerminated = connectionTerminated;
    LiSetLoggingCallback(logMessage);

    LiInitializeVideoCallbacks(&decoder);
    decoder.setup = videoSetup;
    decoder.submitDecodeUnit = submitDecodeUnit;
    decoder.capabilities = CAPABILITY_DIRECT_SUBMIT;

    LiInitializeAudioCallbacks(&audio);
    audio.init = audioInit;
    audio.decodeAndPlaySample = audioPlay;
    // A slow decoder gets 10 ms packets; the surround case covers that size.
    audio.capabilities = surround ? CAPABILITY_SLOW_OPUS_DECODER : 0;

    if (LiStartConnection(&server, &config, &listener, &decoder, &audio, NULL, 0, NULL, 0) != 0) {
        fprintf(stderr, "the client could not connect\n");
        return false;
    }

    if (atomic_load(&videoFormat) != (hevc ? VIDEO_FORMAT_H265 : VIDEO_FORMAT_H264)) {
        fprintf(stderr, "negotiated the wrong codec: 0x%x\n", atomic_load(&videoFormat));
    }
    else if (!waitFor(&receivedFrames, frameCount / 2, 20)) {
        fprintf(stderr, "only %d frames arrived\n", atomic_load(&receivedFrames));
    }
    else {
        int keyFrames = atomic_load(&receivedKeyFrames);

        LiRequestIdrFrame();
        if (!waitFor(&receivedKeyFrames, keyFrames + 1, 10)) {
            fprintf(stderr, "the requested key frame never arrived\n");
        }
        else if (!waitFor(&receivedFrames, frameCount, 20)) {
            fprintf(stderr, "only %d frames arrived\n", atomic_load(&receivedFrames));
        }
        else if (atomic_load(&terminated)) {
            fprintf(stderr, "the stream ended early: %d\n", atomic_load(&terminationError));
        }
        else if (sendInput(), responseContains(host, host->client, "/cancel?" APP_ID_QUERY, "<cancel>1</cancel>")) {
            if (!waitFor(&terminated, 1, 10)) {
                fprintf(stderr, "the host did not tell the client about the cancel\n");
            }
            else if (atomic_load(&terminationError) != ML_ERROR_GRACEFUL_TERMINATION) {
                fprintf(stderr, "ungraceful termination: %d\n", atomic_load(&terminationError));
            }
            else {
                passed = true;
            }
        }
    }

    LiStopConnection();
    printf("  received %d frames, %d of them key frames\n",
           atomic_load(&receivedFrames), atomic_load(&receivedKeyFrames));
    printf("  video codec: %s\n", atomic_load(&videoFormat) == VIDEO_FORMAT_H265 ? "HEVC" : "H.264");
    printf("  audio packets: %d decoded, %d concealed as lost, %d errors\n",
           atomic_load(&audioDecoded), atomic_load(&audioLost), atomic_load(&audioErrors));
    // A couple of packets can be in flight when the stream stops.
    if (atomic_load(&audioErrors) != 0 || atomic_load(&audioLost) > 4) {
        fprintf(stderr, "the audio arrived damaged\n");
        passed = false;
    }
    return passed && responseContains(host, host->client, "/serverinfo", "<currentgame>0</currentgame>");
}

int main(int argc, char** argv) {
    CLIENT_KEYPAIR_CONFIG keyConfig;
    PCLIENT_KEYPAIR client;
    PCLIENT_KEYPAIR stranger;
    Host host;
    int expected;
    int status;

    if (argc != 6 && argc != 9) {
        fprintf(stderr, "usage: %s HTTP_PORT HTTPS_PORT PIN rsa|ec ok|wrong-pin [FRAMES FILE stereo|encrypted|surround]\n", argv[0]);
        return 2;
    }

    memset(&host, 0, sizeof(host));
    host.httpPort = atoi(argv[1]);
    host.httpsPort = atoi(argv[2]);
    expected = strcmp(argv[5], "ok") == 0 ? LI_PS_OK : LI_PS_INCORRECT_PIN;

    memset(&keyConfig, 0, sizeof(keyConfig));
    keyConfig.algorithm = strcmp(argv[4], "ec") == 0 ? "EC" : "RSA";

    setvbuf(stdout, NULL, _IOLBF, 0);
    curl_global_init(CURL_GLOBAL_DEFAULT);
    client = LiGenerateClientKeyPair(&keyConfig);
    stranger = LiGenerateClientKeyPair(&keyConfig);
    if (client == NULL || stranger == NULL) {
        fprintf(stderr, "could not generate client keys\n");
        return 1;
    }
    host.client = client;

    status = pair(&host, argv[3]);
    printf("  pairing status: %d (expected %d)\n", status, expected);
    if (status != expected) {
        return 1;
    }

    if (status == LI_PS_OK) {
        if (host.serverCertPem == NULL || !responseContains(&host, client, "/applist?" APP_ID_QUERY, "Desktop")) {
            fprintf(stderr, "paired client could not read the app list\n");
            return 1;
        }
        printf("  paired client reads /applist\n");

        if (!responseContains(&host, stranger, "/applist?" APP_ID_QUERY, "status_code=\"401\"")) {
            fprintf(stderr, "unpaired client was not rejected\n");
            return 1;
        }
        printf("  unpaired client is rejected\n");

        if (argc == 9) {
            char audioPath[4096];

            snprintf(audioPath, sizeof(audioPath), "%s.pcm", argv[7]);
            frameFile = fopen(argv[7], "wb");
            audioFile = fopen(audioPath, "wb");
            if (frameFile == NULL || audioFile == NULL || !stream(&host, atoi(argv[6]), argv[8])) {
                return 1;
            }
            fclose(frameFile);
            fclose(audioFile);
        }
    }

    free(host.serverCertPem);
    LiFreeClientKeyPair(client);
    LiFreeClientKeyPair(stranger);
    curl_global_cleanup();
    return 0;
}
