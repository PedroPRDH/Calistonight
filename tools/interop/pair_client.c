// SPDX-License-Identifier: GPL-3.0-only
//
// Drives the official Moonlight pairing state machine (moonlight-common-c, src/Pairing.c)
// against a running host, using libcurl as the HTTP transport.
//
// Usage: pair_client HTTP_PORT HTTPS_PORT PIN rsa|ec ok|wrong-pin

#include <curl/curl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "Limelight-internal.h"

// Defined by the connection code of moonlight-common-c, which is not linked here.
LiLogMessage LogMessageCb;

typedef struct {
    uint8_t* data;
    size_t length;
} Body;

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

// Runs the state machine to completion. On success *serverCertPem holds the pinned host certificate.
static int pair(const CLIENT_KEYPAIR* client, const char* pin, int httpPort, int httpsPort,
                char** serverCertPem) {
    PAIRING_CONFIG config;
    PPAIRING_CONTEXT context;
    Body body = { NULL, 0 };
    int status;

    memset(&config, 0, sizeof(config));
    config.pin = pin;
    config.clientCertPem = client->clientCertPem;
    config.clientKeyPem = client->clientKeyPem;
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
            free(*serverCertPem);
            *serverCertPem = strdup(request->unverifiedCertPem);
        }

        snprintf(url, sizeof(url), "%s://127.0.0.1:%d%s%s%s",
                 request->useHttps ? "https" : "http",
                 request->useHttps ? httpsPort : httpPort,
                 request->path,
                 request->query != NULL ? "?" : "",
                 request->query != NULL ? request->query : "");

        // A timeout of 0 means "wait for the PIN"; keep the test bounded anyway.
        if (sendRequest(url, request->useHttps, request->unverifiedCertPem, client,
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

static bool appListContains(const CLIENT_KEYPAIR* client, const char* serverCertPem,
                            int httpsPort, const char* needle) {
    Body body = { NULL, 0 };
    char url[256];
    bool found = false;

    snprintf(url, sizeof(url), "https://127.0.0.1:%d/applist?uniqueid=0123456789ABCDEF", httpsPort);
    if (sendRequest(url, true, serverCertPem, client, 10000L, &body) && body.data != NULL) {
        found = strstr((const char*)body.data, needle) != NULL;
        if (!found) {
            fprintf(stderr, "unexpected /applist response: %s\n", (const char*)body.data);
        }
    }

    free(body.data);
    return found;
}

int main(int argc, char** argv) {
    CLIENT_KEYPAIR_CONFIG keyConfig;
    PCLIENT_KEYPAIR client;
    PCLIENT_KEYPAIR stranger;
    char* serverCertPem = NULL;
    int httpPort;
    int httpsPort;
    int expected;
    int status;

    if (argc != 6) {
        fprintf(stderr, "usage: %s HTTP_PORT HTTPS_PORT PIN rsa|ec ok|wrong-pin\n", argv[0]);
        return 2;
    }

    httpPort = atoi(argv[1]);
    httpsPort = atoi(argv[2]);
    expected = strcmp(argv[5], "ok") == 0 ? LI_PS_OK : LI_PS_INCORRECT_PIN;

    memset(&keyConfig, 0, sizeof(keyConfig));
    keyConfig.algorithm = strcmp(argv[4], "ec") == 0 ? "EC" : "RSA";

    curl_global_init(CURL_GLOBAL_DEFAULT);
    client = LiGenerateClientKeyPair(&keyConfig);
    stranger = LiGenerateClientKeyPair(&keyConfig);
    if (client == NULL || stranger == NULL) {
        fprintf(stderr, "could not generate client keys\n");
        return 1;
    }

    status = pair(client, argv[3], httpPort, httpsPort, &serverCertPem);
    printf("  pairing status: %d (expected %d)\n", status, expected);
    if (status != expected) {
        return 1;
    }

    if (status == LI_PS_OK) {
        if (serverCertPem == NULL || !appListContains(client, serverCertPem, httpsPort, "Desktop")) {
            fprintf(stderr, "paired client could not read the app list\n");
            return 1;
        }
        printf("  paired client reads /applist\n");

        if (!appListContains(stranger, serverCertPem, httpsPort, "status_code=\"401\"")) {
            fprintf(stderr, "unpaired client was not rejected\n");
            return 1;
        }
        printf("  unpaired client is rejected\n");
    }

    free(serverCertPem);
    LiFreeClientKeyPair(client);
    LiFreeClientKeyPair(stranger);
    curl_global_cleanup();
    return 0;
}
