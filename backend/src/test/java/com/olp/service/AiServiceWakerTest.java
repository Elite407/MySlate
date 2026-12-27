package com.olp.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Async;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

class AiServiceWakerTest {

    private final RestTemplate http = mock(RestTemplate.class);
    private final AtomicLong now = new AtomicLong(1_000);
    private final AiServiceWaker waker = new AiServiceWaker(http, "https://ai.example/", now::get);

    @Test
    void asksTheHealthPageOnceEveryFiveMinutes() {
        waker.wake();
        waker.wake();
        now.addAndGet(AiServiceWaker.QUIET_MS - 1);
        waker.wake();
        verify(http, times(1)).getForEntity("https://ai.example/health", String.class);

        now.addAndGet(1);
        waker.wake();
        verify(http, times(2)).getForEntity("https://ai.example/health", String.class);
    }

    @Test
    void aSleepingServiceNeverBreaksTheCaller() {
        when(http.getForEntity(anyString(), any())).thenThrow(new ResourceAccessException("asleep"));
        assertDoesNotThrow(waker::wake);
    }

    @Test
    void noVisitorWaitsForIt() throws Exception {
        assertNotNull(AiServiceWaker.class.getMethod("wake").getAnnotation(Async.class));
    }
}
