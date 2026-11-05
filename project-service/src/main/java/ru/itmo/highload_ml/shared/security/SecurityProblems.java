package ru.itmo.highload_ml.shared.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

public final class SecurityProblems {
    private SecurityProblems() { }
    public static void write(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        if (status == 401) response.setHeader("WWW-Authenticate", "Bearer");
        String title = status == 401 ? "Unauthorized" : "Forbidden";
        response.getWriter().write("{\"type\":\"about:blank\",\"status\":" + status
                + ",\"title\":\"" + title + "\",\"detail\":\"" + title + "\"}");
    }
}
