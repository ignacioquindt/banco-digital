package com.ignacio.banco.seguridad;



import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.web.filter.OncePerRequestFilter;

// Límite local por IP para login, registro y recuperación. Para varias instancias usar Redis/gateway.
public class LimiteSolicitudesFilter extends OncePerRequestFilter {
    private static final int MAX_ENTRADAS = 10_000;
    private static final long VENTANA_MS = 60_000L;
    private static final int MAX_SOLICITUDES = 20;

    // LRU por acceso para evitar que un pico de IPs llene el mapa y bloquee usuarios nuevos.
    private final Map<String, Ventana> ventanas = new LinkedHashMap<>(128, 0.75f, true);
    private record Ventana(long inicio, int cantidad) {}

    private synchronized boolean permitir(String ip) {
        long ahora = System.currentTimeMillis();
        ventanas.entrySet().removeIf(e -> ahora - e.getValue().inicio() > VENTANA_MS);
        Ventana v = ventanas.get(ip);
        if (v == null) {
            if (ventanas.size() >= MAX_ENTRADAS) {
                Iterator<Map.Entry<String, Ventana>> it = ventanas.entrySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            ventanas.put(ip, new Ventana(ahora, 1));
            return true;
        }
        if (v.cantidad() >= MAX_SOLICITUDES) {
            return false;
        }
        ventanas.put(ip, new Ventana(v.inicio(), v.cantidad() + 1));
        return true;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,
            FilterChain chain) throws ServletException,IOException {
        String ruta=request.getServletPath();
        boolean sensible="POST".equals(request.getMethod()) &&
            (ruta.equals("/login") || ruta.startsWith("/api/auth/") || ruta.equals("/api/perfil/password"));
        if(sensible && !permitir(request.getRemoteAddr())) {
            response.setStatus(429);response.setHeader("Retry-After","60");
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"status\":429,\"mensaje\":\"Demasiados intentos. Esperá un minuto.\"}");return;
        }
        chain.doFilter(request,response);
    }
}
