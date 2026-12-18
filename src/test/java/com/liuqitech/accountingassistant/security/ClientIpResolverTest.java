package com.liuqitech.accountingassistant.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClientIpResolverTest {

    @Test
    void untrustedProxyHeadersAreIgnored() {
        ClientIpResolver resolver = new ClientIpResolver("");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("198.51.100.10");
        request.addHeader("X-Forwarded-For", "203.0.113.5");
        request.addHeader("X-Real-IP", "203.0.113.6");

        ClientIpResolver.Resolved resolved = resolver.resolve(request);

        assertEquals("198.51.100.10", resolved.remoteIp());
        assertEquals("198.51.100.10", resolved.clientIp());
    }

    @Test
    void trustedProxyResolvesRightmostUntrustedForwardedAddress() {
        ClientIpResolver resolver = new ClientIpResolver("127.0.0.1, 10.0.0.0/8");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "198.51.100.99, 203.0.113.7, 10.1.2.3");

        ClientIpResolver.Resolved resolved = resolver.resolve(request);

        assertEquals("127.0.0.1", resolved.remoteIp());
        assertEquals("203.0.113.7", resolved.clientIp());
    }

    @Test
    void trustedProxyUsesRealIpWhenForwardedChainHasNoUntrustedHop() {
        ClientIpResolver resolver = new ClientIpResolver("127.0.0.1, 10.0.0.0/8");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "10.1.2.3");
        request.addHeader("X-Real-IP", "203.0.113.8");

        ClientIpResolver.Resolved resolved = resolver.resolve(request);

        assertEquals("127.0.0.1", resolved.remoteIp());
        assertEquals("203.0.113.8", resolved.clientIp());
    }

    @Test
    void supportsIpv6ProxyAddresses() throws Exception {
        ClientIpResolver resolver = new ClientIpResolver("::1");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("0:0:0:0:0:0:0:1");
        request.addHeader("X-Forwarded-For", "2001:db8::5");

        ClientIpResolver.Resolved resolved = resolver.resolve(request);

        assertEquals(InetAddress.getByName("::1").getHostAddress(), resolved.remoteIp());
        assertEquals(InetAddress.getByName("2001:db8::5").getHostAddress(), resolved.clientIp());
    }

    @Test
    void sanitizesHeaderValuesAndRejectsInvalidTrustedProxies() {
        assertEquals("CodexCLI/1.0  In",
                ClientIpResolver.sanitizeHeaderValue("  CodexCLI/1.0\r\nInjected\u0000  ", 16));
        assertEquals("value", ClientIpResolver.sanitizeHeaderValue("value", 0));

        assertThrows(IllegalArgumentException.class, () -> new ClientIpResolver("not-an-ip"));
        assertThrows(IllegalArgumentException.class, () -> new ClientIpResolver("10.0.0.0/33"));
        assertThrows(IllegalArgumentException.class, () -> new ClientIpResolver("10.0.0.0/"));
    }
}
