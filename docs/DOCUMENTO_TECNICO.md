# Documento Técnico — Plataforma de Pagos de Servicios PuntoRed / GestoPago

**Proyecto:** `PuntoRed_Prueba_MAAI-GIDS6102`  
**Arquitectura:** Monorepo multiplataforma (Backend Spring Boot + Frontend Web React + App Móvil Android Flutter)

---

## 1. Enlaces del Proyecto

- **Repositorio GitHub (código fuente completo):** https://github.com/MiguelAlvarezIbarra/PuntoRed_Prueba_MAAI-GIDS6102
- **Aplicación Web en producción (Frontend):** https://puntored-web.onrender.com/
- **Documentación REST del Backend (Swagger UI):** https://puntored-prueba-maai-gids6102.onrender.com/swagger-ui/index.html
- **API Backend base (Render):** https://puntored-prueba-maai-gids6102.onrender.com

---

## 2. Visión General y Principios de Diseño

La plataforma integra el flujo completo de pago de servicios mediante APIs REST conectadas al proveedor **GestoPago México** (`https://gestopago.portalventas.net`, con soporte SSL/TLS configurable mediante TrustStore PKCS12 y protocolos `TLSv1.3` / `TLSv1.2`), manteniendo compatibilidad con **Puntored Servicios H2H - V2** (`https://services.preprodcxr.co/puntored/api/v1`) y el módulo propio de **Onboarding de Clientes, Cuentas de 18 dígitos y Seguridad JWT/2FA**.

Se garantizan los siguientes principios en **Web (`frontend/`)** y **Móvil (`mobile_flutter/`)**:

1. **Identidad unificada Web ↔ Móvil:** Un mismo usuario accede con las mismas credenciales desde la aplicación web o la aplicación móvil Android, compartiendo cuentas, saldos, catálogo y transacciones (`POST /clientes`, `POST /auth/login`, `POST /auth/logout`).
2. **Paridad funcional total Web ↔ Móvil:** Catálogo dinámico con logotipos reales, validación obligatoria de referencias, confirmación explícita con 2FA, switch global de operación (`Respaldo IP` vs `Solo API Real`), historial filtrado por titular y gestión administrativa de clientes.
3. **Sin `@PathVariable` ni `@RequestParam`:** Los endpoints de negocio consumen DTOs tipados validados con `@Valid @RequestBody`.
4. **Secretos externalizados:** Ninguna llave criptográfica, contraseña de base de datos ni credencial de API se expone en el código fuente (`application.properties` delega a variables de entorno y/o `application-local.properties` ignorado por Git).
5. **Control estricto de estado financiero y mensajes limpios:** Ninguna operación se marca como `EXITOSA` sin confirmación de pago. Ante bloqueos de IP o respuestas técnicas del proveedor (`05`, `55`, `82`, `99`), el backend presenta descripciones claras para el usuario final y obedece al **switch global (`usarRespaldoSimulado`)**.

---

## 3. Arquitectura por Capas del Backend (`src/main/java/com/proyecto/servicios/`)

| Capa | Responsabilidad | Componentes principales |
|---|---|---|
| **Controllers** | Exposición REST, validación `@Valid @RequestBody`, control de roles JWT y verificación de pertenencia (IDOR) | `AuthController`, `ClienteController`, `AdminController`, `CuentaController`, `CuentaUsuarioController`, `CatalogoController`, `PuntoredPagoController`, `PagoController`, `ProductoController` |
| **Config & Security** | Autenticación JWT (`JJWT`), validación de sesión activa en BD, cabeceras HTTP de seguridad, sanitización JSON de caracteres de control, interceptor de inactividad y SSL/Feign | `SeguridadGuard`, `AdminGuard`, `SecurityHardeningConfig`, `ActividadSesionInterceptor`, `GestoPagoFeignConfig`, `PuntoredProperties`, `ConfigDB`, `WebConfig` |
| **Clients** | Consumo HTTP hacia APIs oficiales de GestoPago México y Puntored H2H V2 | `GestoPagoServiceClient`, `GestoPagoAuthServiceClient`, `PuntoredApiClient`, `PuntoredHttpResult` |
| **Services** | Renovación automática de token, catálogo persistente + Redis/memoria, token firmado AES-GCM por referencia, 2FA, bloqueo de concurrencia por cuenta y control transaccional | `GestoPagoTokenServiceImpl`, `ProductoService`, `ProductoCacheService`, `PuntoredCatalogoServiceImpl`, `PuntoredPagoServiceImpl`, `ClienteServiceImpl`, `CuentaServiceImpl`, `PagoServiceImpl`, `UsuarioServiceImpl`, `Correo2faService` |
| **Utils & Exceptions** | Sanitización centralizada, validadores RFC/CURP, criptografía AES-GCM/BCrypt/SHA-256 y manejo global `@RestControllerAdvice` | `InputSanitizer`, `CryptoUtil`, `GestoPagoCryptoUtil`, `HashUtil`, `JwtUtil`, `ValidadorRfcCurp`, `GlobalExceptionHandler`, `MensajeError` |
| **Persistence** | Entidades JPA, repositorios y especificaciones JPA seguras | `Cliente`, `Domicilio`, `Cuenta`, `Usuario`, `TransaccionPago`, `Producto`, `GestoPagoToken`, `CatalogoPuntoredCache`, `ClienteSpecification` |

---

## 4. Modelo de Persistencia y Migraciones Flyway

Las migraciones versionadas se encuentran en [`src/main/resources/db/migration/`](../src/main/resources/db/migration/):

| Migración | Contenido principal |
|---|---|
| `V1__create_gestopago_tokens.sql` | Tabla `gestopago_tokens` para persistir y renovar automáticamente tokens de sesión de GestoPago. |
| `V2__create_personas.sql` / `V8__elimina_personas.sql` | Estructura inicial y consolidación final hacia la entidad `clientes`. |
| `V3__create_productos.sql` | Tabla `productos` para catálogo sincronizado de servicios. |
| `V4__onboarding_clientes.sql` | Tablas relacionales `clientes`, `domicilios`, `cuentas` y `usuarios`. |
| `V5__agrega_rol_usuarios.sql` | Control de acceso por rol en `usuarios` (`1 = ADMIN`, `2 = USUARIO_NORMAL`). |
| `V6__catalogos_cerrados_y_longitud_nombre.sql` / `V7__catalogos_paises_nacionalidades.sql` | Catálogos cerrados `cat_paises`, `cat_nacionalidades` y restricciones de estado civil y longitud de nombres. |
| `V9__cuentas_18_caracteres_y_2fa_pagos.sql` | Cuentas bancarias de 18 dígitos (`numero_cuenta`) y tabla `transacciones_pago` con verificación 2FA. |
| `V10__puntored_catalogo_e_historial_pagos.sql` | Metadatos enriquecidos (`logo_url`, `descripcion`, `categoria`, `tipo_operacion`) y trazabilidad completa en `transacciones_pago` (`estado`: `EXITOSA`, `RECHAZADA`, `PENDIENTE`, `NO_CONFIRMADA`; `trace`, `ticket_json`, `proveedor`). |
| `V11__enable_rls_public_tables.sql` | Habilitación de Row Level Security (`ENABLE ROW LEVEL SECURITY`) en tablas públicas. |
| `V12__catalogo_puntored_cache.sql` | Tabla persistente `catalogo_puntored_cache` en PostgreSQL para respaldar el catálogo sincronizado entre reinicios y respetar límites diarios de consulta por IP. |
| `V13__deduplicar_y_unique_productos.sql` | Deduplicación y restricción única `(id_producto, id_servicio)` en `productos` para prevenir errores ante sincronizaciones concurrentes. |

```mermaid
erDiagram
    CLIENTES ||--|| DOMICILIOS : "tiene"
    CLIENTES ||--|| USUARIOS : "autentica"
    CLIENTES ||--o{ CUENTAS : "posee"
    CUENTAS ||--o{ TRANSACCIONES_PAGO : "financia"
    PRODUCTOS }o..o{ TRANSACCIONES_PAGO : "referencia_servicio"
```

---

## 5. Seguridad, Cifrado y Endurecimiento de Entradas

1. **Protección de credenciales y datos en reposo:**
   - Correos cifrados con **AES-256-GCM** e IV aleatorio por registro (`CryptoUtil`) acompañados de índice hash **SHA-256** (`HashUtil`).
   - Contraseñas hasheadas con **BCrypt** y códigos PIN 2FA temporales hasheados con **SHA-256** (`Correo2faService`).
2. **Sesiones JWT, cierre inmediato y prevención IDOR:**
   - `SeguridadGuard` y `AdminGuard` validan firma JWT, vigencia, `usuario.sesionActiva == true` y `cliente.activo != false` directamente en base de datos, impidiendo reutilizar tokens tras cerrar sesión o dar de baja un cliente.
   - `CuentaController`, `PagoController`, `CatalogoController` y `ProductoController` exigen token válido; las consultas, envíos de PIN y pagos validan que la cuenta pertenezca al cliente autenticado (`cuentaPerteneceACliente`), bloqueando accesos cruzados entre cuentas (`HTTP 403`).
3. **2FA del dispositivo en Web y Móvil:**
   - **Web (`deviceAuthService.ts`):** Verificación de plataforma mediante **WebAuthn (`PublicKeyCredential`)** (Windows Hello / PIN del equipo / Touch ID).
   - **Móvil Android (`BiometricService`):** Verificación biométrica nativa (`local_auth`) y almacenamiento cifrado en Keystore (`flutter_secure_storage`).
4. **Integridad transaccional y anti-replay:**
   - Al validar una referencia se emite `tokenValidacion` cifrado con **AES-256-GCM** ligado al servicio, referencia y vigencia temporal.
   - `CuentaServiceImpl` y `PuntoredPagoServiceImpl` aplican bloqueo de concurrencia por cuenta y `@Transactional` para evitar saldos inconsistentes o doble cargo simultáneo, además de impedir el reuso de un `trace` ya ejecutado como `EXITOSA`.
5. **Defensa contra inyección y entradas malformadas (Web, Móvil y Backend):**
   - **Espaciado controlado:** Bloqueo de espacios al inicio o múltiples espacios consecutivos tanto en frontend (`inputSanitizers.ts`, `input_formatters.dart`) como en backend (`InputSanitizer` + `@Pattern`), permitiendo nombres compuestos válidos (por ejemplo `"Miguel Ibarra"`) e impidiendo cadenas con espacios repetidos o solo espacios.
   - **Referencias estrictamente numéricas (GestoPago MX):** Solo se aceptan dígitos (10 dígitos para recargas, paquetes y pines; 8 a 30 dígitos para recaudo de servicios), rechazando letras, signos y espacios.
   - **SQL Injection / LIKE Wildcard / Null Bytes / XSS:** Consultas parametrizadas JPA, escape explícito de `%`, `_` y `\` en `ClienteSpecification`, filtro global Jackson + Servlet contra caracteres de control (`\u0000`) y cabeceras HTTP (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Content-Security-Policy`, `Cache-Control: no-store`). Los logotipos validan estrictamente esquema `http://` o `https://`.

---

## 6. Flujo Funcional y Switch Global de Operación

### 6.1 Catálogo Dinámico (`CatalogoController`)
- **`GET /api/catalogo`** y **`POST /api/catalogo/buscar`**:
  - Sincroniza productos reales de **GestoPago México** (Recargas, Paquetes, Recaudos y Pines Digitales) con logotipos oficiales, descripción, categoría y precio sugerido, respaldado en memoria, Redis y tabla `catalogo_puntored_cache` (`V12`).

### 6.2 Validación Obligatoria de Referencia (`POST /pagos/validar-referencia`)
- Valida el formato numérico de `referencia1` según el tipo de operación antes de permitir el paso a confirmación.
- Cuando se consume GestoPago México, consulta el catálogo/reglas vigentes y retorna `ValidacionReferenciaResponse` con `tokenValidacion` AES-GCM; bloquea explícitamente el pago ante referencias inválidas.

### 6.3 Switch Global: `Respaldo IP` vs `Solo API Real` (`usarRespaldoSimulado`)
- Existe **un único switch global** sincronizado en la barra superior de Web y Móvil:
  - **Modo Oficial + Respaldo IP (Encendido):** Invoca primero la API oficial de GestoPago (`sendTx.do` / catálogo / validación). Si GestoPago rechaza por bloqueo de IP saliente o indisponibilidad técnica (`05`, `55`, `82`, `99`), activa automáticamente la ejecución simulada transparente (`GESTOPAGO_SIMULADO`), descontando saldo de la cuenta seleccionada y registrando la etiqueta visible de simulación.
  - **Modo Normal: Solo API Real (Apagado):** Deshabilita cualquier simulación y devuelve directamente la respuesta limpia de GestoPago México sin exponer trazas ni código interno, dejando el saldo del cliente intacto si la transacción fue rechazada.

### 6.4 Historial de Pagos y Detalle (`POST /pagos/historial`, `POST /pagos/detalle`, `GET /cuentas/mias`)
- Aislado estrictamente al usuario autenticado (`rol == 2`), mostrando logotipo del proveedor, nombre del servicio, fecha, referencia, importe, folio de autorización, estado (`EXITOSA`, `RECHAZADA`, `PENDIENTE`, `NO_CONFIRMADA`), etiqueta de simulación cuando aplica y modal/hoja de detalle con comprobante digital copiable.

---

## 7. Paridad entre Aplicaciones Web y Móvil

| Capacidad | Web (`frontend/`) | Móvil Android (`mobile_flutter/`) |
|---|---|---|
| **Tecnología** | React 18 + TypeScript + Vite 6 + Bootstrap 5 + WebAuthn | Flutter + Dart + Material 3 (`local_auth`, `flutter_secure_storage`) |
| **Autenticación, registro y 2FA del equipo** | `AuthPage.tsx` + `AuthContext.tsx` + `deviceAuthService.ts` | `auth_screen.dart` + `app_state.dart` + `biometric_service.dart` |
| **Catálogo con logotipos y búsqueda en tiempo real** | `ProductosPage.tsx` + `ServiceLogo.tsx` | `catalog_screen.dart` + `ServiceLogoWidget` |
| **Flujo de pago + Switch global (`Respaldo IP` / `Solo API Real`)** | `PagosPage.tsx` + modal de confirmación explícita y 2FA dual | `payment_screen.dart` + hoja de confirmación explícita y 2FA dual |
| **Historial de transacciones + Detalle y comprobante** | `HistorialPage.tsx` | `history_screen.dart` |
| **Cuentas de 18 dígitos y abonos** | `CuentasPage.tsx` | `accounts_screen.dart` |
| **Gestión de clientes (Admin)** | `ClientesPage.tsx` + `ClienteFormModal.tsx` | `clients_admin_screen.dart` |
| **Sanitización anti-espacios / anti-inyección en UI** | `utils/inputSanitizers.ts` | `core/input_formatters.dart` |

---

## 8. Configuración y Pruebas Verificadas

### Variables de entorno principales (ver [`.env.example`](../.env.example) y [`application.properties`](../src/main/resources/application.properties))
- `DATABASE_URL`, `DB_USER`, `DB_PASSWORD`
- `AES_LLAVE`, `JWT_LLAVE`, `JWT_EXPIRACION_MINUTOS`, `SESION_INACTIVIDAD_MINUTOS`
- `GESTOPAGO_URL`, `GESTOPAGO_ID_DISTRIBUIDOR`, `GESTOPAGO_CODIGO_DISPOSITIVO`, `GESTOPAGO_PASSWORD`, `GESTOPAGO_API_KEY`, `GESTOPAGO_TX_AES_KEY`, `GESTOPAGO_TX_AES_IV`, `GESTOPAGO_RESPALDO_SIMULADO`, `GESTOPAGO_SSL_ENABLED`, `GESTOPAGO_SSL_TRUSTSTORE`
- `PUNTORED_API_URL`, `PUNTORED_COMMERCE`, `PUNTORED_POS`, `PUNTORED_TERMINAL`, `PUNTORED_USERNAME`, `PUNTORED_PASSWORD`, `PUNTORED_TX_PASSWORD`
- `RESEND_API_KEY`, `BREVO_API_KEY`, `MAIL_FROM`, `PIN_2FA_MOSTRAR_RESPUESTA`, `CORS_ALLOWED_ORIGINS`

### Suites de verificación
- **Backend (`./gradlew test`):** 41 pruebas JUnit/Mockito (`CoreServicesAndExceptionHandlerTest`, `PagoServiceTest`, `ProductoServiceTest`, `PuntoredServicesTest`).
- **Frontend Web (`npm run build`):** Validación TypeScript + empaquetado de producción Vite.
- **App Móvil Flutter (`flutter analyze --no-fatal-infos`, `flutter test`, `flutter build apk --release`):** 13 pruebas unitarias/widget y compilación APK release (`mobile_flutter/build/app/outputs/flutter-apk/app-release.apk`).
