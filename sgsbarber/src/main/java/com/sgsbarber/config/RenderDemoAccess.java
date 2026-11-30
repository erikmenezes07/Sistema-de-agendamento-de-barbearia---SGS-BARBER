package com.sgsbarber.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

@Component
@Profile("render")
public class RenderDemoAccess extends OncePerRequestFilter {
    private final byte[] expected;
    public RenderDemoAccess(@Value("${DEMO_ACCESS_PASSWORD}") String password) {
        if (password.length() < 16) throw new IllegalArgumentException("DEMO_ACCESS_PASSWORD must have at least 16 characters");
        expected = ("demo:" + password).getBytes(StandardCharsets.UTF_8);
    }
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if ("/healthz".equals(req.getRequestURI()) && "GET".equals(req.getMethod())) {
            res.setStatus(200); res.setContentType("text/plain"); res.getWriter().write("ok"); return;
        }
        String auth = req.getHeader("Authorization");
        boolean allowed = false;
        if (auth != null && auth.startsWith("Basic ")) {
            try { allowed = MessageDigest.isEqual(expected, Base64.getDecoder().decode(auth.substring(6))); }
            catch (IllegalArgumentException ignored) { }
        }
        if (!allowed) {
            res.setHeader("WWW-Authenticate", "Basic realm=\"SGS Barber Demo\"");
            res.setHeader("Cache-Control", "no-store");
            res.sendError(401); return;
        }
        res.setHeader("Cache-Control", "no-store");
        chain.doFilter(req, res);
    }
}
