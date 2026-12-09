package com.seatflow.gateway.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class DownstreamErrorResolverTest {

    private static ResourceAccessException because(Exception cause) {
        return new ResourceAccessException("I/O error", new java.io.IOException(cause));
    }

    @Test
    void aStoppedContainerWhoseNameNoLongerResolvesIsUnavailableNotSlow() {
        assertThat(DownstreamErrorResolver.isReadTimeout(because(new UnknownHostException("catalog-service")))).isFalse();
    }

    @Test
    void refusedAndConnectTimeoutsAreUnavailable() {
        assertThat(DownstreamErrorResolver.isReadTimeout(because(new ConnectException("refused")))).isFalse();
        assertThat(DownstreamErrorResolver.isReadTimeout(because(new HttpConnectTimeoutException("connect")))).isFalse();
    }

    @Test
    void aReadTimeoutIsSlow() {
        assertThat(DownstreamErrorResolver.isReadTimeout(because(new HttpTimeoutException("request timed out")))).isTrue();
        assertThat(DownstreamErrorResolver.isReadTimeout(because(new SocketTimeoutException("read timed out")))).isTrue();
    }

    @Test
    void theServiceIsNamedFromThePath() {
        assertThat(DownstreamErrorResolver.serviceName("/api/catalog/zones")).isEqualTo("catalog");
        assertThat(DownstreamErrorResolver.serviceName("/api/auth/login")).isEqualTo("login service");
        assertThat(DownstreamErrorResolver.serviceName("/api/unknown/x")).isEqualTo("service");
        assertThat(DownstreamErrorResolver.serviceName("/actuator/health")).isEqualTo("service");
    }
}
