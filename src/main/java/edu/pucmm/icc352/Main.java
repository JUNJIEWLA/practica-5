package edu.pucmm.icc352;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import io.javalin.http.staticfiles.Location;
import io.javalin.rendering.template.JavalinThymeleaf;
import io.javalin.websocket.WsContext;
import org.jasypt.util.text.AES256TextEncryptor;
import servicios.GestionDb;

import java.util.Base64;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import io.javalin.http.UploadedFile;

public class Main {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, WsContext> adminsConectados = new ConcurrentHashMap<>();
    private static final Map<String, ConversacionChat> conversaciones = new ConcurrentHashMap<>();
    private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    public static void main(String[] args) {
        System.out.println("=============================================");
        System.out.println("Iniciando aplicación del blog...");
        System.out.println("=============================================");

        // Forzamos la inicialización de la BD para mantener el comportamiento
        // existente.
        GestionDb.getInstancia();

        // 1. INICIAR SERVIDOR
        Javalin app = Javalin.create(config -> {
            config.staticFiles.add("/public", Location.CLASSPATH);
            config.fileRenderer(new JavalinThymeleaf());
        }).start(7000);

        // --- CONFIGURACIÓN DE JASYPT (Requisito #5) ---
        AES256TextEncryptor encriptador = new AES256TextEncryptor();
        encriptador.setPassword("mi_clave_secreta_super_segura_352"); // Contraseña maestra para encriptar/desencriptar

        // --- FILTRO: REVISAR COOKIE EN CADA PETICIÓN (Requisito #5) ---
        app.before(ctx -> {
            Usuario usuarioSession = ctx.sessionAttribute("usuario");
            String cookieRecordarme = ctx.cookie("usuario_cookie");

            // Si NO hay sesión iniciada, pero SÍ hay una cookie guardada en el navegador
            if (usuarioSession == null && cookieRecordarme != null) {
                try {
                    // Desencriptamos la cookie para sacar el nombre de usuario
                    String usernameDescifrado = encriptador.decrypt(cookieRecordarme);
                    Usuario u = GestionDb.getInstancia().getUsuarioPorUsername(usernameDescifrado);

                    if (u != null) {
                        ctx.sessionAttribute("usuario", u); // Le iniciamos la sesión mágicamente
                    }
                } catch (Exception e) {
                    // Si alguien intentó hackear o modificar la cookie, dará error al desencriptar.
                    // La borramos.
                    ctx.removeCookie("usuario_cookie");
                }
            }
        });

        // 2. RUTA INICIO Muestra lista de artículos
        // 2. RUTA INICIO (Con Paginación - Requisito #3)
        app.get("/", ctx -> {
            // Obtener el número de página de la URL (Ej: /?pagina=2). Si no hay nada,
            // asumimos que es la página 1.
            int paginaActual = ctx.queryParamAsClass("pagina", Integer.class).getOrDefault(1);
            int articulosPorPagina = 5;

            // Buscar SOLO los 5 artículos de esta página
            List<Articulo> articulos = GestionDb.getInstancia().getArticulosPaginados(paginaActual, articulosPorPagina);

            // Calcular cuántas páginas hay en total
            long totalArticulos = GestionDb.getInstancia().getTotalArticulos();
            // Math.ceil redondea hacia arriba (Ej: si hay 11 artículos, 11/5 = 2.2 -> Sube
            // a 3 páginas)
            int totalPaginas = (int) Math.ceil((double) totalArticulos / articulosPorPagina);

            Map<String, Object> modelo = new HashMap<>();
            modelo.put("listaArticulos", articulos);
            modelo.put("paginaActual", paginaActual);
            modelo.put("totalPaginas", totalPaginas); // Mandamos este dato al HTML para dibujar los botones
            modelo.put("session", ctx.sessionAttributeMap());

            ctx.render("templates/Index.html", modelo);
        });

        // 2.1 ENDPOINT AJAX PARA PAGINACIÓN SIN RECARGAR PÁGINA
        app.get("/api/articulos", ctx -> {
            int paginaActual = ctx.queryParamAsClass("pagina", Integer.class).getOrDefault(1);
            int articulosPorPagina = 5;

            List<Articulo> articulos = GestionDb.getInstancia().getArticulosPaginados(paginaActual, articulosPorPagina);
            long totalArticulos = GestionDb.getInstancia().getTotalArticulos();
            int totalPaginas = (int) Math.ceil((double) totalArticulos / articulosPorPagina);

            Map<String, Object> respuesta = new HashMap<>();
            respuesta.put("paginaActual", paginaActual);
            respuesta.put("totalPaginas", totalPaginas);
            respuesta.put("articulos", articulos.stream().map(Main::aDtoArticulo).toList());
            ctx.json(respuesta);
        });

        // 3. RUTAS DE LOGIN
        app.get("/login", ctx -> ctx.render("templates/login.html"));

        // --- RUTAS DE LOGIN ACTUALIZADAS ---
        app.post("/login", ctx -> {
            String usuario = ctx.formParam("username");
            String pass = ctx.formParam("password");
            boolean recordar = ctx.formParam("recordarme") != null; // Verificamos si marcó la casilla

            Usuario u = GestionDb.getInstancia().autenticarUsuario(usuario, pass);

            if (u != null) {
                ctx.sessionAttribute("usuario", u);

                // Si marcó la casilla, creamos la cookie encriptada
                if (recordar) {
                    String textoEncriptado = encriptador.encrypt(u.getUsername());
                    // Guardamos la cookie por 7 días (604800 segundos)
                    ctx.cookie("usuario_cookie", textoEncriptado, 604800);
                }

                ctx.redirect("/");
            } else {
                Map<String, Object> modelo = new HashMap<>();
                modelo.put("error", true);
                ctx.render("templates/login.html", modelo);
            }
        });

        app.get("/logout", ctx -> {
            ctx.req().getSession().invalidate(); // Borramos la sesión
            ctx.removeCookie("usuario_cookie"); // MUY IMPORTANTE: Borramos la cookie al salir
            ctx.redirect("/");
        });

        // 4. CREAR ARTÍCULO
        app.get("/crear-articulo", ctx -> {
            if (ctx.sessionAttribute("usuario") == null) {
                ctx.redirect("/login");
                return;
            }
            ctx.render("templates/crear-articulo.html");
        });

        app.post("/procesar-articulo", ctx -> {
            Usuario u = ctx.sessionAttribute("usuario");
            if (u == null) {
                ctx.redirect("/login");
                return;
            }

            String titulo = ctx.formParam("titulo");
            String cuerpo = ctx.formParam("cuerpo");
            String tags = ctx.formParam("etiquetas");

            Articulo art = new Articulo(0, titulo, cuerpo, u, new java.util.Date());

            if (tags != null && !tags.isEmpty()) {
                for (String tag : tags.split(",")) {
                    art.getListaEtiquetas().add(new Etiqueta(0, tag.trim()));
                }
            }
            GestionDb.getInstancia().crearArticulo(art);
            ctx.redirect("/");
        });

        // 5. VER DETALLE DE ARTÍCULO
        app.get("/articulo/{id}", ctx -> {
            // Convertimos el ID de la URL a numero
            long id = Long.parseLong(ctx.pathParam("id"));

            Articulo art = GestionDb.getInstancia().getArticuloPorId(id);

            if (art != null) {
                Map<String, Object> modelo = new HashMap<>();
                modelo.put("articulo", art);
                modelo.put("session", ctx.sessionAttributeMap());
                ctx.render("templates/detalle-articulo.html", modelo);
            } else {
                ctx.status(404).result("Error 404: Artículo no encontrado");
            }
        });

        // 6. COMENTAR EN UN ARTÍCULO
        app.post("/articulo/{id}/comentario", ctx -> {
            Usuario u = ctx.sessionAttribute("usuario");
            if (u == null) {
                ctx.redirect("/login");
                return;
            }

            long id = Long.parseLong(ctx.pathParam("id"));
            String comentario = ctx.formParam("comentario");

            Articulo art = GestionDb.getInstancia().getArticuloPorId(id);
            if (art != null) {
                Comentario c = new Comentario(0, comentario, u, art);
                art.getListaComentarios().add(c);
            }
            ctx.redirect("/articulo/" + id);
        });

        // 7. BORRAR ARTÍCULO
        app.get("/borrar-articulo/{id}", ctx -> {
            Usuario u = ctx.sessionAttribute("usuario");
            if (u != null && (u.isAdministrator() || u.isAutor())) {
                long id = Long.parseLong(ctx.pathParam("id"));
                GestionDb.getInstancia().borrarArticulo(id);
            }
            ctx.redirect("/");
        });

        // 8. BUSCAR POR ETIQUETA (Requisito #4)
        app.get("/etiquetas/{etiqueta}", ctx -> {
            String etiqueta = ctx.pathParam("etiqueta"); // Sacamos la etiqueta de la URL

            // Buscamos los artículos usando el método nuevo
            List<Articulo> articulosFiltrados = GestionDb.getInstancia().getArticulosPorEtiqueta(etiqueta);

            Map<String, Object> modelo = new HashMap<>();
            modelo.put("listaArticulos", articulosFiltrados);
            modelo.put("etiquetaFiltro", etiqueta); // Para decirle al HTML que estamos filtrando
            modelo.put("totalPaginas", 1); // Apagamos la paginación temporalmente
            modelo.put("paginaActual", 1);
            modelo.put("session", ctx.sessionAttributeMap());

            ctx.render("templates/Index.html", modelo);
        });

        // --- REQUISITO #6: PERFIL Y FOTO EN BASE64 ---

        // 1. Mostrar la página del perfil
        app.get("/perfil", ctx -> {
            Usuario u = ctx.sessionAttribute("usuario");
            if (u == null) {
                ctx.redirect("/login");
                return;
            }
            Map<String, Object> modelo = new HashMap<>();
            modelo.put("session", ctx.sessionAttributeMap());
            ctx.render("templates/perfil.html", modelo);
        });

        // 2. Procesar la foto subida
        app.post("/perfil/foto", ctx -> {
            Usuario u = ctx.sessionAttribute("usuario");
            if (u == null) {
                ctx.redirect("/login");
                return;
            }

            // Atrapamos el archivo que el usuario subió en el formulario
            UploadedFile fotoObtenida = ctx.uploadedFile("foto");

            if (fotoObtenida != null && fotoObtenida.size() > 0) {
                try {
                    // Magia: Convertimos el archivo a una lista de bytes
                    byte[] bytesImagen = fotoObtenida.content().readAllBytes();

                    // Magia 2: Convertimos los bytes a texto Base64
                    String base64String = Base64.getEncoder().encodeToString(bytesImagen);

                    // Le agregamos la "cabecera" para que el HTML sepa que es una imagen
                    String fotoFinal = "data:" + fotoObtenida.contentType() + ";base64," + base64String;

                    // Se la asignamos al usuario y actualizamos la Base de Datos
                    u.setFotoBase64(fotoFinal);
                    GestionDb.getInstancia().actualizarUsuario(u);

                    // Actualizamos la sesión para que el cambio se vea de inmediato
                    ctx.sessionAttribute("usuario", u);

                } catch (Exception e) {
                    System.out.println("Error al procesar la imagen: " + e.getMessage());
                }
            }
            ctx.redirect("/perfil");
        });

        // --- CONSOLA DE CHAT PARA ADMIN/AUTOR ---
        app.get("/admin/chat", ctx -> {
            Usuario usuario = ctx.sessionAttribute("usuario");
            if (usuario == null) {
                ctx.redirect("/login");
                return;
            }

            if (!(usuario.isAdministrator() || usuario.isAutor())) {
                ctx.status(403).result("Acceso denegado");
                return;
            }

            Map<String, Object> modelo = new HashMap<>();
            modelo.put("session", ctx.sessionAttributeMap());
            ctx.render("templates/chat-admin.html", modelo);
        });

        // --- WEBSOCKET DE CHAT VISITANTE / ADMIN ---
        app.ws("/ws/chat", ws -> {
            ws.onConnect(ctx -> {
                String rol = limpiarTexto(ctx.queryParam("role"), 20).toLowerCase();

                if ("admin".equals(rol)) {
                    Usuario usuario = ctx.sessionAttribute("usuario");
                    if (usuario == null || !(usuario.isAdministrator() || usuario.isAutor())) {
                        ctx.closeSession(1008, "No autorizado");
                        return;
                    }

                    String adminSocketId = UUID.randomUUID().toString();
                    ctx.attribute("adminSocketId", adminSocketId);
                    adminsConectados.put(adminSocketId, ctx);
                    enviarEstadoAdmin(ctx);
                    return;
                }

                String nombreVisitante = limpiarTexto(ctx.queryParam("name"), 40);
                if (nombreVisitante.isBlank()) {
                    nombreVisitante = "Visitante";
                }
                final String nombreVisitanteFinal = nombreVisitante;

                String conversacionId = limpiarTexto(ctx.queryParam("conversationId"), 80);
                if (conversacionId.isBlank()) {
                    conversacionId = UUID.randomUUID().toString();
                }

                ConversacionChat conversacion = conversaciones.computeIfAbsent(
                        conversacionId,
                        id -> new ConversacionChat(id, nombreVisitanteFinal));

                conversacion.nombreVisitante = nombreVisitante;
                conversacion.socketVisitante = ctx;

                ctx.attribute("conversationId", conversacionId);
                ctx.attribute("role", "visitor");

                Map<String, Object> payload = new HashMap<>();
                payload.put("type", "visitor_connected");
                payload.put("conversationId", conversacion.id);
                payload.put("visitorName", conversacion.nombreVisitante);
                payload.put("messages", conversacion.mensajes);
                enviarJsonSeguro(ctx, payload);
                difundirEstadoAAdmins();
            });

            ws.onMessage(ctx -> {
                String rol = limpiarTexto(ctx.queryParam("role"), 20).toLowerCase();

                try {
                    Map<String, Object> body = JSON.readValue(ctx.message(), new TypeReference<>() {
                    });
                    if ("admin".equals(rol)) {
                        procesarMensajeAdmin(ctx, body);
                    } else {
                        procesarMensajeVisitante(ctx, body);
                    }
                } catch (Exception e) {
                    enviarJsonSeguro(ctx, Map.of("type", "error", "message", "Mensaje inválido"));
                }
            });

            ws.onClose(ctx -> {
                String rol = limpiarTexto(ctx.queryParam("role"), 20).toLowerCase();

                if ("admin".equals(rol)) {
                    String adminSocketId = ctx.attribute("adminSocketId");
                    if (adminSocketId != null) {
                        adminsConectados.remove(adminSocketId);
                    }
                    return;
                }

                String conversacionId = ctx.attribute("conversationId");
                if (conversacionId == null) {
                    return;
                }

                ConversacionChat conversacion = conversaciones.get(conversacionId);
                if (conversacion != null && conversacion.socketVisitante == ctx) {
                    conversacion.socketVisitante = null;
                    difundirEstadoAAdmins();
                }
            });

            ws.onError(ctx -> {
                String rol = limpiarTexto(ctx.queryParam("role"), 20).toLowerCase();
                if ("admin".equals(rol)) {
                    String adminSocketId = ctx.attribute("adminSocketId");
                    if (adminSocketId != null) {
                        adminsConectados.remove(adminSocketId);
                    }
                }
            });
        });
    }

    private static void procesarMensajeVisitante(WsContext ctx, Map<String, Object> body) {
        String conversacionId = ctx.attribute("conversationId");
        if (conversacionId == null) {
            return;
        }

        ConversacionChat conversacion = conversaciones.get(conversacionId);
        if (conversacion == null) {
            return;
        }

        String mensaje = limpiarTexto((String) body.get("message"), 1000);
        if (mensaje.isBlank()) {
            return;
        }

        Map<String, Object> chatMsg = crearMensaje("visitor", conversacion.nombreVisitante, mensaje, conversacion.id);
        conversacion.mensajes.add(chatMsg);

        enviarJsonSeguro(ctx, Map.of("type", "message", "message", chatMsg));
        difundirMensajeAAdmins(chatMsg);
        difundirEstadoAAdmins();
    }

    private static void procesarMensajeAdmin(WsContext ctx, Map<String, Object> body) {
        Usuario admin = ctx.sessionAttribute("usuario");
        if (admin == null || !(admin.isAdministrator() || admin.isAutor())) {
            return;
        }

        String conversacionId = limpiarTexto((String) body.get("conversationId"), 80);
        String mensaje = limpiarTexto((String) body.get("message"), 1000);
        if (conversacionId.isBlank() || mensaje.isBlank()) {
            return;
        }

        ConversacionChat conversacion = conversaciones.get(conversacionId);
        if (conversacion == null) {
            enviarJsonSeguro(ctx, Map.of("type", "error", "message", "Conversación no encontrada"));
            return;
        }

        Map<String, Object> chatMsg = crearMensaje("admin", admin.getNombre(), mensaje, conversacion.id);
        conversacion.mensajes.add(chatMsg);

        if (conversacion.socketVisitante != null && conversacion.socketVisitante.session.isOpen()) {
            enviarJsonSeguro(conversacion.socketVisitante, Map.of("type", "message", "message", chatMsg));
        }

        difundirMensajeAAdmins(chatMsg);
        difundirEstadoAAdmins();
    }

    private static Map<String, Object> crearMensaje(String senderType, String senderName, String text,
            String conversationId) {
        Map<String, Object> mensaje = new HashMap<>();
        mensaje.put("senderType", senderType);
        mensaje.put("senderName", senderName);
        mensaje.put("text", text);
        mensaje.put("conversationId", conversationId);
        mensaje.put("timestamp", FORMATO_FECHA.format(Instant.now()));
        return mensaje;
    }

    private static void enviarEstadoAdmin(WsContext adminCtx) {
        List<Map<String, Object>> resumenConversaciones = conversaciones.values().stream().map(c -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", c.id);
            map.put("visitorName", c.nombreVisitante);
            map.put("isOnline", c.socketVisitante != null && c.socketVisitante.session.isOpen());
            map.put("messages", c.mensajes);
            return map;
        }).toList();

        enviarJsonSeguro(adminCtx, Map.of("type", "admin_state", "conversations", resumenConversaciones));
    }

    private static void difundirEstadoAAdmins() {
        adminsConectados.values().forEach(Main::enviarEstadoAdmin);
    }

    private static void difundirMensajeAAdmins(Map<String, Object> msg) {
        adminsConectados.values().forEach(ctx -> enviarJsonSeguro(ctx, Map.of("type", "message", "message", msg)));
    }

    private static void enviarJsonSeguro(WsContext ctx, Object payload) {
        try {
            if (ctx.session.isOpen()) {
                ctx.send(JSON.writeValueAsString(payload));
            }
        } catch (Exception e) {
            // No hacemos throw para no romper el websocket por un socket caído.
        }
    }

    private static String limpiarTexto(String texto, int limite) {
        if (texto == null) {
            return "";
        }
        String limpio = texto.trim();
        if (limpio.length() > limite) {
            return limpio.substring(0, limite);
        }
        return limpio;
    }

    private static Map<String, Object> aDtoArticulo(Articulo articulo) {
        Map<String, Object> dto = new HashMap<>();
        dto.put("id", articulo.getId());
        dto.put("titulo", articulo.getTitulo());
        dto.put("autor", articulo.getAutor() != null ? articulo.getAutor().getNombre() : "Desconocido");
        dto.put("fecha", articulo.getFecha() != null ? articulo.getFecha().toString() : "");
        dto.put("resumen", articulo.getResumen());
        dto.put("etiquetas", articulo.getListaEtiquetas().stream().map(Etiqueta::getEtiqueta).toList());
        return dto;
    }

    private static class ConversacionChat {
        String id;
        String nombreVisitante;
        WsContext socketVisitante;
        List<Map<String, Object>> mensajes = new CopyOnWriteArrayList<>();

        ConversacionChat(String id, String nombreVisitante) {
            this.id = id;
            this.nombreVisitante = nombreVisitante;
        }
    }
}