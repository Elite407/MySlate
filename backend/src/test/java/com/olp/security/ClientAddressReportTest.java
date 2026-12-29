package com.olp.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class ClientAddressReportTest {

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("10.237.24.79");
        request.addHeader("X-Forwarded-For", "203.0.113.7, 49.36.1.2, 10.237.24.79");
        request.addHeader("CF-Connecting-IP", "49.36.1.2");
        request.addHeader("True-Client-IP", "evil.example\nfake log line");
        request.addHeader("X-Vercel-Forwarded-For", "2405:201:1::5");
        return request;
    }

    @Test
    void showsWhichHeadersAgreeWithoutShowingAnyAddress() {
        String line = ClientAddressReport.describe(request());
        assertEquals("connection=private-1 X-Forwarded-For=documentation-2>public-3>private-1 X-Real-IP=none "
                + "CF-Connecting-IP=public-3 True-Client-IP=not-an-address-4 X-Vercel-Forwarded-For=public-5", line);
    }

    @Test
    void stopsAfterTheFirstFewRequests(CapturedOutput output) {
        ClientAddressReport report = new ClientAddressReport();
        for (int i = 0; i < 50; i++) report.report(request());
        assertEquals(20, output.getOut().split("\\[client-address]", -1).length - 1);
        assertFalse(output.getOut().contains("49.36.1.2"));
    }
}
