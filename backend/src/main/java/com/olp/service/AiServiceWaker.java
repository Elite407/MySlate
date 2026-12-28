package com.olp.service;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * Wakes the ai-service before it is needed. On a free host it sleeps when idle and takes far longer to wake than
 * a child's answer may wait, so without this the first mistakes of a session get the local rules only.
 *
 * <p>Nothing depends on the answer: a failure is ignored, and the local rules still stand in.</p>
 */
@Component
public class AiServiceWaker {

    private static final Logger log = LoggerFactory.getLogger(AiServiceWaker.class);
    /** Shorter than the 15 idle minutes after which the host puts it to sleep. */
    static final long QUIET_MS = Duration.ofMinutes(5).toMillis();

    private final RestTemplate http;
    private final String healthUrl;
    private final LongSupplier clock;
    private final AtomicLong lastTry = new AtomicLong(Long.MIN_VALUE);

    @Autowired
    public AiServiceWaker(@Value("${app.ai.service-url:http://localhost:8000}") String aiServiceUrl) {
        this(slowClient(), aiServiceUrl, System::currentTimeMillis);
    }

    AiServiceWaker(RestTemplate http, String aiServiceUrl, LongSupplier clock) {
        this.http = http;
        this.healthUrl = aiServiceUrl.trim().replaceAll("/+$", "") + "/health";
        this.clock = clock;
    }

    /** Returns at once. At most one request every five minutes, however many children start. */
    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void wake() {
        long now = clock.getAsLong();
        long last = lastTry.get();
        if (last != Long.MIN_VALUE && now - last < QUIET_MS) return;
        if (!lastTry.compareAndSet(last, now)) return; // Another thread is asking.
        try {
            http.getForEntity(healthUrl, String.class);
        } catch (RestClientException e) {
            log.info("The ai-service did not answer a wake-up call: {}", e.getClass().getSimpleName());
        }
    }

    /** Waits as long as a cold start may take. It runs on a background thread, so no visitor waits with it. */
    private static RestTemplate slowClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(90));
        return new RestTemplate(factory);
    }
}
