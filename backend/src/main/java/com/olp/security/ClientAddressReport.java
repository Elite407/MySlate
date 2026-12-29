package com.olp.security;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Finds out which header carries a visitor's real address behind the host's proxies (issue 68), so sign-in limits can
 * use it. Logs the first few sign-in requests after each start, and never an address: only what kind it is, and which
 * headers hold the same one. Remove once AUTH_TRUSTED_PROXY is settled.
 *
 * <p>To see which headers a caller can forge, send one with an address reserved for documentation, such as
 * 203.0.113.7. It shows up as "documentation", which no real visitor has.</p>
 */
class ClientAddressReport {

    private static final Logger log = LoggerFactory.getLogger(ClientAddressReport.class);
    private static final int REPORTS_PER_START = 20;
    private static final String[] HEADERS = {"X-Forwarded-For", "X-Real-IP", "CF-Connecting-IP", "True-Client-IP", "X-Vercel-Forwarded-For"};

    private final AtomicInteger reported = new AtomicInteger();

    void report(HttpServletRequest request) {
        if (reported.get() >= REPORTS_PER_START || reported.incrementAndGet() > REPORTS_PER_START) return;
        log.info("[client-address] {}", describe(request));
    }

    static String describe(HttpServletRequest request) {
        Map<String, String> names = new LinkedHashMap<>();
        StringBuilder line = new StringBuilder("connection=").append(nameOf(request.getRemoteAddr(), names));
        for (String header : HEADERS) {
            String value = request.getHeader(header);
            line.append(' ').append(header).append('=');
            if (value == null) {
                line.append("none");
                continue;
            }
            String[] hops = value.split(",", 11);
            for (int i = 0; i < Math.min(hops.length, 10); i++) {
                line.append(i == 0 ? "" : ">").append(nameOf(hops[i].trim(), names));
            }
        }
        return line.toString();
    }

    /** "public-1", "private-2" and so on: the same address gets the same name within one line, and no meaning outside it. */
    private static String nameOf(String address, Map<String, String> names) {
        String known = names.get(address);
        if (known != null) return known;
        String name = kindOf(address) + "-" + (names.size() + 1);
        names.put(address, name);
        return name;
    }

    private static String kindOf(String address) {
        // Only digits, letters a-f, dots and colons, so nothing here can start a name lookup.
        if (!address.matches("(\\d{1,3}\\.){3}\\d{1,3}|(?=.*:)[0-9a-fA-F:.]{2,45}")) return "not-an-address";
        if (address.matches("(192\\.0\\.2|198\\.51\\.100|203\\.0\\.113)\\..*") || address.toLowerCase().startsWith("2001:db8:")) {
            return "documentation";
        }
        try {
            InetAddress parsed = InetAddress.getByName(address);
            if (parsed.isLoopbackAddress()) return "loopback";
            boolean uniqueLocal = parsed.getAddress().length == 16 && (parsed.getAddress()[0] & 0xfe) == 0xfc;
            return parsed.isSiteLocalAddress() || uniqueLocal ? "private" : "public";
        } catch (java.net.UnknownHostException e) {
            return "not-an-address";
        }
    }
}
