# Revisión de seguridad OWASP API Top 10 (2023)

Notas técnicas sobre los controles de seguridad implementados en `banco-digital`, los problemas detectados durante la revisión y lo que quedaría por ajustar para un despliegue real en producción.

## 1. Controles mapeados a OWASP API Top 10

| Categoría | Qué se busca evitar | Cómo está resuelto hoy | Cómo se prueba |
|---|---|---|---|
| **API1:2023 - Broken Object Level Authorization (BOLA/IDOR)** | Que un usuario autenticado consulte o transfiera plata desde cuentas de otro usuario. | `CuentaService` y `TransferenciaService` validan propiedad contra `UsuarioActualService` y devuelven `404` si la cuenta no pertenece al usuario. | `SeguridadIntegracionTest` verifica que el usuario B recibe `404` al consultar cuentas o movimientos de A. |
| **API2:2023 - Broken Authentication** | Fuerza bruta, secuestro de sesión o reutilización de tokens de recuperación. | `BCryptPasswordEncoder`, cookies `HttpOnly` + `SameSite=Lax`, timeout de sesión de 30 min, cierre de sesiones al cambiar la clave y rate limit por IP. | `SeguridadIntegracionTest` prueba `401` sin sesión, expiración tras cambio de clave y token de recuperación de un solo uso. |
| **API3:2023 - Broken Object Property Level Authorization** | Fuga de campos internos (`passwordHash`) o asignación indebida de propiedades. | DTOs separados de las entidades JPA para entrada y salida JSON. | `SeguridadIntegracionTest` comprueba que ni las respuestas ni `/v3/api-docs` expongan `password` o `passwordHash`. |
| **API4:2023 - Unrestricted Resource Consumption** | Saturación del filtro de rate limit o consultas sin límite de tamaño. | Paginación con `Pageable`, límite de 20 req/min en rutas sensibles y LRU de 10.000 entradas en `LimiteSolicitudesFilter`. | Revisión de `LimiteSolicitudesFilter.java`. |
| **API5:2023 - Broken Function Level Authorization** | Que un cliente común llame endpoints de administración. | `@EnableMethodSecurity` y `@PreAuthorize("hasRole('ADMIN')")` en `AdminController`. | `SeguridadIntegracionTest` valida `403` cuando un `ROLE_CLIENTE` pide `/api/admin/usuarios`. |
| **API8:2023 - Security Misconfiguration** | Clickjacking, MIME sniffing, XSS, CSRF o contenedores corriendo como root. | Headers en `SecurityConfig` (`CSP`, `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`), CSRF activo, `ddl-auto=validate` y `USER banco` en el `Dockerfile`. | `SeguridadIntegracionTest` valida los 5 headers y el rechazo `403` sin token CSRF. |
| **API9:2023 - Improper Inventory Management** | Dejar endpoints de diagnóstico o pruebas abiertas sin querer. | `swagger-ui.supported-submit-methods=` deshabilita ejecución desde la UI; Actuator solo expone `health,info,metrics` con detalles solo si hay sesión. | `application.properties` y `SecurityConfig.java`. |

## 2. Hallazgos encontrados y corregidos

1. **Faltaban headers HTTP de seguridad explícitos** (`SecurityConfig.java`)
   - Se agregaron `Content-Security-Policy` (sin `'unsafe-inline'` en scripts), `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer` y `Permissions-Policy`.
   - Se sumaron assertions en `SeguridadIntegracionTest` para verificar que salgan en las respuestas.

2. **Posible bloqueo global en `LimiteSolicitudesFilter.java`**
   - Antes, cuando el `HashMap` llegaba a 10.000 IPs, rechazaba cualquier IP nueva hasta que venciera alguna ventana.
   - Se cambió a `LinkedHashMap` con orden por acceso (LRU) para descartar la entrada más vieja al llegar al tope sin cortar el servicio a usuarios legítimos.

3. **Falta de chequeos automáticos de seguridad en CI**
   - Se agregó `.github/workflows/devsecops.yml` con Gitleaks (secretos), CodeQL (SAST Java/JS) y Trivy (dependencias Maven/npm, Dockerfile e imagen Docker).

## 3. Pendientes para entorno productivo real

- **Rate limiting distribuido:** `LimiteSolicitudesFilter` guarda estado en memoria; con más de una instancia conviene moverlo a Redis o al API Gateway y validar `X-Forwarded-For` solo si viene de un proxy confiable.
- **OpenAPI en producción:** en un perfil `prod` real conviene apagar `springdoc.api-docs.enabled=false` y `springdoc.swagger-ui.enabled=false`.
- **HTTPS / HSTS:** terminar TLS en el reverse proxy y sumar `Strict-Transport-Security`.
