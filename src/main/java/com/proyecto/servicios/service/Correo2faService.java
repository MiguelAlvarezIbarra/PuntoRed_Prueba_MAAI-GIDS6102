package com.proyecto.servicios.service;

import com.proyecto.servicios.model.puntored.PagoPuntoredResponse;
import com.proyecto.servicios.util.HashUtil;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Servicio encargado de hashear y enviar el PIN de autenticacion 2FA al correo electronico del cliente.
 * Soporta APIs HTTP HTTPS (Brevo / Resend, ideales para Render Free donde SMTP 587 suele estar bloqueado)
 * y JavaMailSender SMTP tradicional, con plantilla HTML responsiva para clientes moviles y web.
 */
@Service
@Slf4j
public class Correo2faService {

    private static final String BREVO_API_URL = "https://api.brevo.com/v3/smtp/email";
    private static final String RESEND_API_URL = "https://api.resend.com/emails";
    private static final String RESEND_DEFAULT_FROM = "PuntoRed Seguridad <onboarding@resend.dev>";

    private final JavaMailSender mailSender;
    private final HashUtil hashUtil;
    private final RestTemplate restTemplate;

    @Value("${spring.mail.username:}")
    private String remitente;

    @Value("${seguridad.2fa.correo.remitente:}")
    private String remitenteHttp;

    @Value("${seguridad.2fa.correo.brevo-api-key:}")
    private String brevoApiKey;

    @Value("${seguridad.2fa.correo.resend-api-key:}")
    private String resendApiKey;

    @Value("${seguridad.2fa.expiracion-minutos:5}")
    private long expiracionMinutos = 5;

    public Correo2faService(ObjectProvider<JavaMailSender> mailSenderProvider, HashUtil hashUtil) {
        this.mailSender = mailSenderProvider.getIfAvailable();
        this.hashUtil = hashUtil;
        this.restTemplate = crearRestTemplate();
    }

    private static RestTemplate crearRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(7000);
        return new RestTemplate(factory);
    }

    public String hashearPin(String pin) {
        return hashUtil.sha256(pin);
    }

    public boolean enviarPinPorCorreo(String correoDestino, String nombreCliente, String pin) {
        if (correoDestino == null || !correoDestino.contains("@")) {
            log.warn("No se envio PIN 2FA: el cliente no tiene un correo valido registrado");
            return false;
        }

        String asunto = "🔐 Código de verificación 2FA PuntoRed: " + pin;
        String cuerpoTexto = construirMensajeTexto(nombreCliente, pin);
        String cuerpoHtml = construirMensajeHtml(nombreCliente, pin);
        return enviarCorreoContenido(
                correoDestino, nombreCliente, "PuntoRed Seguridad", "PIN 2FA", asunto, cuerpoTexto, cuerpoHtml);
    }

    /**
     * Envia por correo electronico el comprobante digital (ticket) de una operacion
     * tanto cuando fue aceptada (1 / EXITOSA) como cuando fue rechazada (-1 / RECHAZADA).
     */
    public boolean enviarComprobantePago(
            String correoDestino,
            String nombreCliente,
            PagoPuntoredResponse resp) {
        if (resp == null || correoDestino == null || !correoDestino.contains("@")) {
            log.warn("No se envio comprobante de pago: correo destino invalido o respuesta nula");
            return false;
        }

        boolean exitosa = "EXITOSA".equalsIgnoreCase(resp.getEstado());
        boolean rechazada = "RECHAZADA".equalsIgnoreCase(resp.getEstado());
        int indicador = resp.getIndicadorResultado() != null
                ? resp.getIndicadorResultado()
                : (exitosa ? 1 : -1);
        String indicadorStr = String.valueOf(indicador);
        String producto = tieneTexto(resp.getNombreProducto())
                ? resp.getNombreProducto()
                : (tieneTexto(resp.getNombreServicio()) ? resp.getNombreServicio() : "Servicio PuntoRed");
        String estadoDesc = exitosa
                ? "Operación Aceptada"
                : (rechazada ? "Operación Rechazada" : "Operación Pendiente / No Confirmada");

        String asunto = (exitosa
                ? "✅ Comprobante de Pago Aceptado (1)"
                : (rechazada ? "❌ Comprobante de Operación Rechazada (-1)" : "⏳ Comprobante de Operación Pendiente"))
                + " — " + producto + " | PuntoRed";

        String cuerpoTexto = construirComprobanteTexto(nombreCliente, resp, producto, estadoDesc, indicadorStr);
        String cuerpoHtml = construirComprobanteHtml(nombreCliente, resp, producto, estadoDesc, indicadorStr, exitosa, rechazada);
        return enviarCorreoContenido(
                correoDestino, nombreCliente, "PuntoRed Comprobantes", "comprobante de pago", asunto, cuerpoTexto, cuerpoHtml);
    }

    private boolean enviarCorreoContenido(
            String correoDestino,
            String nombreCliente,
            String senderName,
            String conceptoLog,
            String asunto,
            String cuerpoTexto,
            String cuerpoHtml) {
        if (tieneTexto(brevoApiKey)) {
            if (enviarPorBrevo(correoDestino, nombreCliente, senderName, conceptoLog, asunto, cuerpoTexto, cuerpoHtml)) {
                return true;
            }
        }

        if (tieneTexto(resendApiKey)) {
            if (enviarPorResend(correoDestino, conceptoLog, asunto, cuerpoTexto, cuerpoHtml)) {
                return true;
            }
        }

        if (mailSender == null || !tieneTexto(remitente)) {
            log.info("Envio de {} registrado sin salida de email (sin SMTP/Brevo/Resend configurado)", conceptoLog);
            return false;
        }

        return enviarPorSmtp(correoDestino.trim(), conceptoLog, asunto, cuerpoTexto, cuerpoHtml);
    }

    private boolean enviarPorSmtp(
            String correoDestino,
            String conceptoLog,
            String asunto,
            String cuerpoTexto,
            String cuerpoHtml) {
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            if (mimeMessage != null) {
                MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, StandardCharsets.UTF_8.name());
                helper.setFrom(remitente.trim());
                helper.setTo(correoDestino);
                helper.setSubject(asunto);
                helper.setText(cuerpoTexto, cuerpoHtml);
                mailSender.send(mimeMessage);
                log.info("Correo HTML SMTP con {} enviado exitosamente al cliente", conceptoLog);
                return true;
            }

            SimpleMailMessage mensaje = new SimpleMailMessage();
            mensaje.setFrom(remitente.trim());
            mensaje.setTo(correoDestino);
            mensaje.setSubject(asunto);
            mensaje.setText(cuerpoTexto);
            mailSender.send(mensaje);
            log.info("Correo SMTP con {} enviado exitosamente al cliente", conceptoLog);
            return true;
        } catch (Exception e) {
            log.warn("No fue posible enviar el correo SMTP de {} ({}).",
                    conceptoLog, e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean enviarPorBrevo(
            String correoDestino,
            String nombreCliente,
            String senderName,
            String conceptoLog,
            String asunto,
            String cuerpoTexto,
            String cuerpoHtml) {
        String senderEmail = resolverRemitente();
        if (!tieneTexto(senderEmail)) {
            log.warn("BREVO_API_KEY configurado pero falta MAIL_FROM o MAIL_USERNAME como remitente verificado");
            return false;
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("api-key", brevoApiKey.trim());

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("sender", Map.of("name", senderName, "email", senderEmail));
            body.put("to", List.of(Map.of("email", correoDestino.trim(),
                    "name", tieneTexto(nombreCliente) ? nombreCliente.trim() : correoDestino.trim())));
            body.put("subject", asunto);
            body.put("textContent", cuerpoTexto);
            body.put("htmlContent", cuerpoHtml);

            ResponseEntity<String> resp = restTemplate.postForEntity(
                    BREVO_API_URL, new HttpEntity<>(body, headers), String.class);
            boolean ok = resp.getStatusCode().is2xxSuccessful();
            if (ok) {
                log.info("Correo HTML de {} enviado exitosamente via Brevo API", conceptoLog);
            }
            return ok;
        } catch (Exception e) {
            log.warn("Fallo envio de correo ({}) via Brevo API ({}).", conceptoLog, e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean enviarPorResend(
            String correoDestino,
            String conceptoLog,
            String asunto,
            String cuerpoTexto,
            String cuerpoHtml) {
        String sender = resolverRemitente();
        String fromHeader = tieneTexto(sender) ? sender : RESEND_DEFAULT_FROM;
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(resendApiKey.trim());

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("from", fromHeader);
            body.put("to", List.of(correoDestino.trim()));
            body.put("subject", asunto);
            body.put("text", cuerpoTexto);
            body.put("html", cuerpoHtml);

            ResponseEntity<String> resp = restTemplate.postForEntity(
                    RESEND_API_URL, new HttpEntity<>(body, headers), String.class);
            boolean ok = resp.getStatusCode().is2xxSuccessful();
            if (ok) {
                log.info("Correo HTML de {} enviado exitosamente via Resend API", conceptoLog);
            }
            return ok;
        } catch (Exception e) {
            log.warn("Fallo envio de correo ({}) via Resend API ({}).", conceptoLog, e.getClass().getSimpleName());
            return false;
        }
    }

    private String resolverRemitente() {
        if (tieneTexto(remitenteHttp)) {
            return remitenteHttp.trim();
        }
        if (tieneTexto(remitente)) {
            return remitente.trim();
        }
        return "";
    }

    private String construirMensajeTexto(String nombreCliente, String pin) {
        String saludo = tieneTexto(nombreCliente) ? nombreCliente.trim() : "cliente";
        long mins = expiracionMinutos > 0 ? expiracionMinutos : 5;
        return "Hola " + saludo + ",\n\n"
                + "Tu código PIN de autenticación (2FA) para autorizar tu pago o recarga en PuntoRed es: " + pin + "\n\n"
                + "Vigencia: " + mins + " minutos (un solo uso).\n"
                + "No compartas este código con nadie.\n"
                + "Si no solicitaste esta operación, ignora este mensaje.";
    }

    String construirMensajeHtml(String nombreCliente, String pin) {
        String nombreSeguro = escapeHtml(tieneTexto(nombreCliente) ? nombreCliente.trim() : "Cliente");
        String pinSeguro = escapeHtml(pin != null ? pin.trim() : "");
        long mins = expiracionMinutos > 0 ? expiracionMinutos : 5;

        return """
                <!DOCTYPE html>
                <html lang="es">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1.0">
                  <title>Código 2FA PuntoRed</title>
                </head>
                <body style="margin:0;padding:0;background-color:#f1f5f9;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#0f172a;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#f1f5f9;padding:28px 14px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="max-width:540px;background-color:#ffffff;border-radius:18px;overflow:hidden;border:1px solid #e2e8f0;box-shadow:0 8px 24px rgba(15,23,42,0.08);">
                          <!-- Cabecera Fintech -->
                          <tr>
                            <td style="background:linear-gradient(135deg,#0f172a 0%%,#1e3a8a 55%%,#2563eb 100%%);padding:26px 28px;text-align:left;">
                              <div style="display:inline-block;background-color:rgba(255,255,255,0.14);color:#e0f2fe;font-size:11px;font-weight:700;letter-spacing:1px;text-transform:uppercase;padding:5px 11px;border-radius:999px;margin-bottom:10px;">
                                PuntoRed • Seguridad H2H V2
                              </div>
                              <h1 style="margin:0;font-size:22px;line-height:1.3;font-weight:800;color:#ffffff;">
                                Código de verificación 2FA
                              </h1>
                              <p style="margin:6px 0 0 0;font-size:13px;color:#bfdbfe;">
                                Autorización de pago o recarga electrónica
                              </p>
                            </td>
                          </tr>

                          <!-- Cuerpo -->
                          <tr>
                            <td style="padding:28px 28px 20px 28px;">
                              <p style="margin:0 0 12px 0;font-size:15px;line-height:1.6;color:#1e293b;">
                                Hola <strong>%s</strong>,
                              </p>
                              <p style="margin:0 0 22px 0;font-size:14px;line-height:1.6;color:#475569;">
                                Recibimos una solicitud para autorizar una operación desde tu cuenta. Ingresa el siguiente PIN de seguridad de 6 dígitos en la app para confirmar:
                              </p>

                              <!-- Tarjeta PIN -->
                              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#eff6ff;border:1.5px dashed #60a5fa;border-radius:14px;margin-bottom:20px;">
                                <tr>
                                  <td align="center" style="padding:22px 16px;">
                                    <div style="font-size:11px;font-weight:700;letter-spacing:1.2px;text-transform:uppercase;color:#1d4ed8;margin-bottom:8px;">
                                      Tu PIN temporal de autorización
                                    </div>
                                    <div style="font-family:'Courier New',Courier,monospace;font-size:36px;font-weight:800;letter-spacing:9px;color:#0f172a;line-height:1.2;">
                                      %s
                                    </div>
                                  </td>
                                </tr>
                              </table>

                              <!-- Chips informativos -->
                              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="margin-bottom:22px;">
                                <tr>
                                  <td width="50%%" style="padding-right:6px;">
                                    <div style="background-color:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:10px 12px;text-align:center;">
                                      <div style="font-size:11px;color:#64748b;text-transform:uppercase;font-weight:600;">Vigencia</div>
                                      <div style="font-size:14px;font-weight:700;color:#0f172a;margin-top:2px;">%d minutos</div>
                                    </div>
                                  </td>
                                  <td width="50%%" style="padding-left:6px;">
                                    <div style="background-color:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:10px 12px;text-align:center;">
                                      <div style="font-size:11px;color:#64748b;text-transform:uppercase;font-weight:600;">Uso</div>
                                      <div style="font-size:14px;font-weight:700;color:#0f172a;margin-top:2px;">Único e intransferible</div>
                                    </div>
                                  </td>
                                </tr>
                              </table>

                              <!-- Alerta de seguridad -->
                              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#fffbeb;border-left:4px solid #f59e0b;border-radius:8px;">
                                <tr>
                                  <td style="padding:12px 14px;font-size:12.5px;line-height:1.5;color:#92400e;">
                                    <strong>Consejo de seguridad:</strong> Nunca compartas este código por WhatsApp, llamada ni mensajes. Si no solicitaste este movimiento, ignora este correo y revisa tus movimientos en la app.
                                  </td>
                                </tr>
                              </table>
                            </td>
                          </tr>

                          <!-- Footer -->
                          <tr>
                            <td style="background-color:#f8fafc;border-top:1px solid #e2e8f0;padding:16px 28px;text-align:center;">
                              <p style="margin:0;font-size:12px;color:#64748b;">
                                Mensaje automático de seguridad • <strong>PuntoRed App Móvil</strong>
                              </p>
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(nombreSeguro, pinSeguro, mins);
    }

    private String construirComprobanteTexto(
            String nombreCliente,
            PagoPuntoredResponse resp,
            String producto,
            String estadoDesc,
            String indicadorStr) {
        StringBuilder sb = new StringBuilder();
        sb.append("Hola ").append(tieneTexto(nombreCliente) ? nombreCliente.trim() : "Cliente").append(",\n\n");
        sb.append("Comprobante Digital GestoPago / PuntoRed\n");
        sb.append("Estado: ").append(estadoDesc).append("\n");
        sb.append("Resultado (-1 / 1): ").append(indicadorStr).append("\n");
        sb.append("Producto: ").append(producto).append("\n");
        if (tieneTexto(resp.getNombreServicio())) {
            sb.append("Servicio: ").append(resp.getNombreServicio()).append("\n");
        }
        sb.append("Referencia: ").append(resp.getReferencia1() != null ? resp.getReferencia1() : "—").append("\n");
        sb.append("Importe: $").append(resp.getMonto() != null ? resp.getMonto() : "0.00").append(" MXN\n");
        if (tieneTexto(resp.getUpc())) {
            sb.append("UPC: ").append(resp.getUpc()).append("\n");
        }
        sb.append("Autorización / Folio: ")
                .append(tieneTexto(resp.getCodigoAutorizacion()) ? resp.getCodigoAutorizacion() : indicadorStr)
                .append("\n");
        if (tieneTexto(resp.getIdTransaccionProveedor())) {
            sb.append("Folio Proveedor: ").append(resp.getIdTransaccionProveedor()).append("\n");
        }
        if (tieneTexto(resp.getTrace())) {
            sb.append("Trace: ").append(resp.getTrace()).append("\n");
        }
        if (tieneTexto(resp.getPinContenido())) {
            sb.append("PIN Digital: ").append(resp.getPinContenido()).append("\n");
        }
        sb.append("Saldo Anterior: $").append(resp.getSaldoAnterior()).append("\n");
        sb.append("Saldo Actual: $").append(resp.getSaldoNuevo()).append("\n");
        if (tieneTexto(resp.getMensaje())) {
            sb.append("Detalle: ").append(resp.getMensaje()).append("\n");
        }
        if (tieneTexto(resp.getLeyenda())) {
            sb.append("\nLeyenda / Aclaraciones, Apelaciones y Quejas:\n").append(resp.getLeyenda()).append("\n");
        }
        return sb.toString();
    }

    private String construirComprobanteHtml(
            String nombreCliente,
            PagoPuntoredResponse resp,
            String producto,
            String estadoDesc,
            String indicadorStr,
            boolean exitosa,
            boolean rechazada) {
        String colorGrad = exitosa
                ? "linear-gradient(135deg,#064e3b 0%,#059669 100%)"
                : (rechazada
                        ? "linear-gradient(135deg,#7f1d1d 0%,#dc2626 100%)"
                        : "linear-gradient(135deg,#78350f 0%,#d97706 100%)");
        String badgeBg = exitosa ? "#dcfce7" : (rechazada ? "#fee2e2" : "#fef3c7");
        String badgeFg = exitosa ? "#166534" : (rechazada ? "#991b1b" : "#92400e");
        String modalidad = Boolean.TRUE.equals(resp.getSimulada())
                ? "Simulación / Respaldo Automático"
                : "API Oficial GestoPago / PuntoRed";

        StringBuilder filas = new StringBuilder();
        agregarFilaComprobanteHtml(filas, "Producto", producto);
        agregarFilaComprobanteHtml(filas, "Servicio", resp.getNombreServicio());
        agregarFilaComprobanteHtml(filas, "Estado", estadoDesc);
        agregarFilaComprobanteHtml(filas, "Resultado (-1 / 1)", indicadorStr);
        agregarFilaComprobanteHtml(filas, "UPC enviado", tieneTexto(resp.getUpc()) ? resp.getUpc() : "—");
        agregarFilaComprobanteHtml(filas, "Referencia", resp.getReferencia1());
        agregarFilaComprobanteHtml(filas, "Importe", "$" + (resp.getMonto() != null ? resp.getMonto() : "0.00") + " MXN");
        agregarFilaComprobanteHtml(filas, "Autorización", tieneTexto(resp.getCodigoAutorizacion()) ? resp.getCodigoAutorizacion() : indicadorStr);
        if (tieneTexto(resp.getIdTransaccionProveedor())) {
            agregarFilaComprobanteHtml(filas, "Folio Proveedor", resp.getIdTransaccionProveedor());
        }
        if (tieneTexto(resp.getTrace())) {
            agregarFilaComprobanteHtml(filas, "Trace", resp.getTrace());
        }
        if (tieneTexto(resp.getPinContenido())) {
            agregarFilaComprobanteHtml(filas, "PIN Digital", resp.getPinContenido());
        }
        agregarFilaComprobanteHtml(filas, "Saldo Anterior -> Nuevo",
                "$" + resp.getSaldoAnterior() + " → $" + resp.getSaldoNuevo());
        agregarFilaComprobanteHtml(filas, "Modalidad", modalidad);

        String leyendaHtml = tieneTexto(resp.getLeyenda())
                ? """
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#eff6ff;border-left:4px solid #2563eb;border-radius:8px;margin-top:16px;">
                    <tr>
                      <td style="padding:12px 14px;font-size:12.5px;line-height:1.5;color:#1e3a8a;">
                        <strong>Leyenda / Aclaraciones, Apelaciones y Quejas:</strong><br/>%s
                      </td>
                    </tr>
                  </table>
                  """.formatted(escapeHtml(resp.getLeyenda()))
                : "";

        return """
                <!DOCTYPE html>
                <html lang="es">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1.0">
                  <title>%s</title>
                </head>
                <body style="margin:0;padding:0;background-color:#f1f5f9;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#0f172a;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="background-color:#f1f5f9;padding:24px 12px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="max-width:560px;background-color:#ffffff;border-radius:16px;overflow:hidden;border:1px solid #e2e8f0;">
                          <tr>
                            <td style="background:%s;padding:22px 26px;color:#ffffff;">
                              <span style="display:inline-block;background-color:%s;color:%s;font-size:11px;font-weight:800;padding:4px 10px;border-radius:999px;margin-bottom:8px;">
                                %s (%s)
                              </span>
                              <h1 style="margin:0;font-size:20px;font-weight:800;">%s</h1>
                              <p style="margin:4px 0 0 0;font-size:13px;opacity:0.9;">%s</p>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:22px 26px;">
                              <p style="margin:0 0 14px 0;font-size:14px;color:#334155;">
                                Hola <strong>%s</strong>, adjuntamos el ticket completo de tu operación:
                              </p>
                              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" style="border:1px solid #e2e8f0;border-radius:10px;overflow:hidden;">
                                %s
                              </table>
                              %s
                            </td>
                          </tr>
                          <tr>
                            <td style="background-color:#f8fafc;border-top:1px solid #e2e8f0;padding:14px 26px;text-align:center;font-size:12px;color:#64748b;">
                              Comprobante digital enviado automáticamente • <strong>PuntoRed / GestoPago</strong>
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(
                escapeHtml(estadoDesc),
                colorGrad,
                badgeBg,
                badgeFg,
                escapeHtml(estadoDesc.toUpperCase()),
                escapeHtml(indicadorStr),
                escapeHtml(producto),
                escapeHtml(tieneTexto(resp.getMensaje()) ? resp.getMensaje() : estadoDesc),
                escapeHtml(tieneTexto(nombreCliente) ? nombreCliente.trim() : "Cliente"),
                filas.toString(),
                leyendaHtml
        );
    }

    private void agregarFilaComprobanteHtml(StringBuilder sb, String label, String valor) {
        sb.append("<tr>")
                .append("<td style=\"padding:8px 12px;font-size:12.5px;color:#64748b;border-bottom:1px solid #f1f5f9;\">")
                .append(escapeHtml(label))
                .append("</td>")
                .append("<td style=\"padding:8px 12px;font-size:12.5px;font-weight:700;color:#0f172a;text-align:right;border-bottom:1px solid #f1f5f9;\">")
                .append(escapeHtml(tieneTexto(valor) ? valor : "—"))
                .append("</td>")
                .append("</tr>");
    }

    private String escapeHtml(String input) {
        if (input == null) {
            return "";
        }
        return input.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private boolean tieneTexto(String value) {
        return value != null && !value.isBlank();
    }
}
