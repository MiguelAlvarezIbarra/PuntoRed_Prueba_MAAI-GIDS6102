package com.proyecto.servicios.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.model.catalogo.CodigoPostalResponse;
import com.proyecto.servicios.model.catalogo.CorreoCheckResponse;
import com.proyecto.servicios.model.catalogo.RegistroCatalogosResponse;
import com.proyecto.servicios.model.catalogo.RegistroCatalogosResponse.EntidadFederativaItem;
import com.proyecto.servicios.model.catalogo.RegistroCatalogosResponse.RangoIngresoItem;
import com.proyecto.servicios.repositorys.sf.CatNacionalidadRepository;
import com.proyecto.servicios.repositorys.sf.CatPaisRepository;
import com.proyecto.servicios.repositorys.sf.ClienteRepository;
import com.proyecto.servicios.repositorys.sf.UsuarioRepository;
import com.proyecto.servicios.util.EmailDomainValidator;
import com.proyecto.servicios.util.HashUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Proveedor de catalogos para registro de clientes y autocompletado por Codigo Postal en Mexico.
 * Consume APIs publicas externas (flagcdn/countries para paises, zippopotam.us y Nominatim OSM
 * para codigos postales y colonias) con cache en memoria y respaldo local deterministico.
 */
@Service
@Slf4j
public class RegistroCatalogoService {

    private static final String URL_PAISES_API = "https://flagcdn.com/es/codes.json";
    private static final String URL_ZIPPOPOTAM_MX = "https://api.zippopotam.us/mx/%s";
    private static final String URL_NOMINATIM_MX =
            "https://nominatim.openstreetmap.org/search?postalcode=%s&country=Mexico&format=json&addressdetails=1&limit=1";

    private static final List<String> PROFESIONES_CATALOGO = List.of(
            "Ingeniero(a) en Sistemas / Software",
            "Desarrollador(a) Web y Movil",
            "Administrador(a) de Empresas",
            "Contador(a) Publico(a)",
            "Abogado(a)",
            "Medico(a) General / Especialista",
            "Enfermero(a)",
            "Docente / Profesor(a)",
            "Arquitecto(a)",
            "Disenador(a) Grafico / UX",
            "Analista de Datos / BI",
            "Consultor(a) de Tecnologias de Informacion",
            "Ingeniero(a) Industrial",
            "Ingeniero(a) Civil",
            "Comerciante / Locatario(a)",
            "Emprendedor(a) / Empresario(a)",
            "Ejecutivo(a) de Ventas",
            "Empleado(a) Administrativo(a)",
            "Asesor(a) Financiero(a) / Bancario(a)",
            "Mercadologo(a) / Publicista",
            "Psicologo(a)",
            "Trabajador(a) Independiente / Freelancer",
            "Servidor(a) Publico(a)",
            "Tecnico(a) Especializado(a)",
            "Operador(a) / Logistica y Transporte",
            "Chef / Gastronomia",
            "Quimico(a) / Biologo(a)",
            "Estudiante Universitario",
            "Investigador(a) Academico(a)",
            "Trabajador(a) Agricola / Agroindustria",
            "Jubilado(a) / Pensionado(a)",
            "Hogar / Trabajo Domestico"
    );

    private static final List<RangoIngresoItem> RANGOS_INGRESO = List.of(
            new RangoIngresoItem("RANGO_1", "Menos de $10,000 MXN", new BigDecimal("7500.00")),
            new RangoIngresoItem("RANGO_2", "$10,000 a $20,000 MXN", new BigDecimal("15000.00")),
            new RangoIngresoItem("RANGO_3", "$20,001 a $35,000 MXN", new BigDecimal("27500.00")),
            new RangoIngresoItem("RANGO_4", "$35,001 a $50,000 MXN", new BigDecimal("42500.00")),
            new RangoIngresoItem("RANGO_5", "$50,001 a $80,000 MXN", new BigDecimal("65000.00")),
            new RangoIngresoItem("RANGO_6", "$80,001 a $120,000 MXN", new BigDecimal("100000.00")),
            new RangoIngresoItem("RANGO_7", "Mas de $120,000 MXN", new BigDecimal("150000.00"))
    );

    private static final List<EntidadFederativaItem> ESTADOS_MEXICO_CURP = List.of(
            new EntidadFederativaItem("AS", "Aguascalientes"),
            new EntidadFederativaItem("BC", "Baja California"),
            new EntidadFederativaItem("BS", "Baja California Sur"),
            new EntidadFederativaItem("CC", "Campeche"),
            new EntidadFederativaItem("CL", "Coahuila"),
            new EntidadFederativaItem("CM", "Colima"),
            new EntidadFederativaItem("CS", "Chiapas"),
            new EntidadFederativaItem("CH", "Chihuahua"),
            new EntidadFederativaItem("DF", "Ciudad de Mexico"),
            new EntidadFederativaItem("DG", "Durango"),
            new EntidadFederativaItem("GT", "Guanajuato"),
            new EntidadFederativaItem("GR", "Guerrero"),
            new EntidadFederativaItem("HG", "Hidalgo"),
            new EntidadFederativaItem("JC", "Jalisco"),
            new EntidadFederativaItem("MC", "Estado de Mexico"),
            new EntidadFederativaItem("MN", "Michoacan"),
            new EntidadFederativaItem("MS", "Morelos"),
            new EntidadFederativaItem("NT", "Nayarit"),
            new EntidadFederativaItem("NL", "Nuevo Leon"),
            new EntidadFederativaItem("OC", "Oaxaca"),
            new EntidadFederativaItem("PL", "Puebla"),
            new EntidadFederativaItem("QT", "Queretaro"),
            new EntidadFederativaItem("QR", "Quintana Roo"),
            new EntidadFederativaItem("SP", "San Luis Potosi"),
            new EntidadFederativaItem("SL", "Sinaloa"),
            new EntidadFederativaItem("SR", "Sonora"),
            new EntidadFederativaItem("TC", "Tabasco"),
            new EntidadFederativaItem("TS", "Tamaulipas"),
            new EntidadFederativaItem("TL", "Tlaxcala"),
            new EntidadFederativaItem("VZ", "Veracruz"),
            new EntidadFederativaItem("YN", "Yucatan"),
            new EntidadFederativaItem("ZS", "Zacatecas"),
            new EntidadFederativaItem("NE", "Nacido en el Extranjero")
    );

    private static final Map<String, String> NORMALIZACION_ESTADOS = Map.ofEntries(
            Map.entry("distrito federal", "Ciudad de México"),
            Map.entry("ciudad de mexico", "Ciudad de México"),
            Map.entry("nuevo leon", "Nuevo León"),
            Map.entry("queretaro", "Querétaro"),
            Map.entry("yucatan", "Yucatán"),
            Map.entry("michoacan", "Michoacán"),
            Map.entry("michoacan de ocampo", "Michoacán"),
            Map.entry("san luis potosi", "San Luis Potosí"),
            Map.entry("mexico", "Estado de México"),
            Map.entry("coahuila de zaragoza", "Coahuila"),
            Map.entry("veracruz de ignacio de la llave", "Veracruz")
    );

    private static final Map<String, CodigoPostalResponse> RESPALDO_CP = Map.of(
            "37800", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "37800",
                    "Guanajuato", "Dolores Hidalgo",
                    List.of("Centro", "Ciudad Dolores Hidalgo", "Las Flores", "Loma Bonita", "Vista Hermosa", "Lindavista", "Independencia", "Fovissste", "Renacimiento"),
                    "RESPALDO_LOCAL"),
            "06000", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "06000",
                    "Ciudad de México", "Cuauhtémoc", List.of("Centro (Área 1)", "Centro (Área 2)", "Centro"), "RESPALDO_LOCAL"),
            "06600", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "06600",
                    "Ciudad de México", "Cuauhtémoc", List.of("Juárez"), "RESPALDO_LOCAL"),
            "11560", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "11560",
                    "Ciudad de México", "Miguel Hidalgo", List.of("Polanco", "Polanco IV Sección"), "RESPALDO_LOCAL"),
            "37000", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "37000",
                    "Guanajuato", "León", List.of("León de los Aldama Centro", "Centro"), "RESPALDO_LOCAL"),
            "36000", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "36000",
                    "Guanajuato", "Guanajuato", List.of("Guanajuato Centro", "Zona Centro"), "RESPALDO_LOCAL"),
            "44100", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "44100",
                    "Jalisco", "Guadalajara", List.of("Guadalajara Centro"), "RESPALDO_LOCAL"),
            "64000", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "64000",
                    "Nuevo León", "Monterrey", List.of("Monterrey Centro", "Centro"), "RESPALDO_LOCAL"),
            "76000", new CodigoPostalResponse(0, "Codigo postal encontrado", true, "76000",
                    "Querétaro", "Querétaro", List.of("Centro", "Centro Histórico"), "RESPALDO_LOCAL")
    );

    private static final List<String> NACIONALIDADES_DEFAULT = List.of(
            "Mexicano", "Estadounidense", "Canadiense", "Español", "Colombiano",
            "Argentino", "Brasileño", "Chileno", "Peruano", "Ecuatoriano",
            "Venezolano", "Guatemalteco", "Salvadoreño", "Hondureño", "Costarricense",
            "Panameño", "Cubano", "Dominicano", "Uruguayo", "Paraguayo",
            "Boliviano", "Nicaragüense", "Beliceño", "Haitiano", "Jamaicano",
            "Alemán", "Francés", "Italiano", "Británico", "Portugués",
            "Neerlandés", "Suizo", "Sueco", "Noruego", "Danés", "Polaco",
            "Ruso", "Ucraniano", "Chino", "Japonés", "Coreano", "Indio",
            "Australiano", "Neozelandés", "Otra nacionalidad"
    );

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final CatPaisRepository catPaisRepository;
    private final CatNacionalidadRepository catNacionalidadRepository;

    private final AtomicReference<List<String>> cachePaises = new AtomicReference<>();
    private final Map<String, CodigoPostalResponse> cacheCodigosPostales = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private ClienteRepository clienteRepository;

    @Autowired(required = false)
    private UsuarioRepository usuarioRepository;

    @Autowired(required = false)
    private HashUtil hashUtil;

    public void setRepositoriosCorreo(
            ClienteRepository clienteRepository,
            UsuarioRepository usuarioRepository,
            HashUtil hashUtil) {
        this.clienteRepository = clienteRepository;
        this.usuarioRepository = usuarioRepository;
        this.hashUtil = hashUtil;
    }

    @Autowired
    public RegistroCatalogoService(
            ObjectMapper objectMapper,
            CatPaisRepository catPaisRepository,
            CatNacionalidadRepository catNacionalidadRepository) {
        this(crearRestTemplateConTimeouts(), objectMapper, catPaisRepository, catNacionalidadRepository);
    }

    public RegistroCatalogoService(
            RestTemplate restTemplate,
            ObjectMapper objectMapper,
            CatPaisRepository catPaisRepository,
            CatNacionalidadRepository catNacionalidadRepository) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.catPaisRepository = catPaisRepository;
        this.catNacionalidadRepository = catNacionalidadRepository;
    }

    private static RestTemplate crearRestTemplateConTimeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(4500);
        factory.setReadTimeout(4500);
        return new RestTemplate(factory);
    }

    public RegistroCatalogosResponse obtenerCatalogosRegistro() {
        String fuentePaises = "API_INTERNACIONAL_CON_RESPALDO";
        List<String> paises = cachePaises.get();
        if (paises == null || paises.isEmpty()) {
            paises = cargarPaisesDesdeApiYBase();
            cachePaises.set(paises);
        }

        List<String> nacionalidades = cargarNacionalidades();
        return new RegistroCatalogosResponse(
                0,
                "Catalogos cargados correctamente",
                fuentePaises,
                paises,
                nacionalidades,
                PROFESIONES_CATALOGO,
                RANGOS_INGRESO,
                ESTADOS_MEXICO_CURP
        );
    }

    public boolean esPaisReconocido(String pais) {
        if (pais == null || pais.isBlank()) {
            return false;
        }
        List<String> lista = cachePaises.get();
        if (lista == null || lista.isEmpty()) {
            lista = cargarPaisesDesdeApiYBase();
            cachePaises.set(lista);
        }
        return lista.stream().anyMatch(p -> p.equalsIgnoreCase(pais.trim()));
    }

    public CodigoPostalResponse consultarCodigoPostal(String codigoPostal) {
        if (codigoPostal == null || !codigoPostal.trim().matches("^\\d{5}$")) {
            return new CodigoPostalResponse(
                    1,
                    "El codigo postal debe contener exactamente 5 digitos",
                    false,
                    codigoPostal,
                    "",
                    "",
                    Collections.emptyList(),
                    "VALIDACION"
            );
        }

        String cp = codigoPostal.trim();
        CodigoPostalResponse cached = cacheCodigosPostales.get(cp);
        if (cached != null) {
            return cached;
        }

        String estadoZip = "";
        Set<String> colonias = new LinkedHashSet<>();
        boolean zipOk = false;

        try {
            ResponseEntity<String> zipResp = restTemplate.getForEntity(
                    String.format(URL_ZIPPOPOTAM_MX, cp),
                    String.class
            );
            if (zipResp.getStatusCode().is2xxSuccessful() && zipResp.getBody() != null) {
                JsonNode root = objectMapper.readTree(zipResp.getBody());
                JsonNode places = root.path("places");
                if (places.isArray() && !places.isEmpty()) {
                    zipOk = true;
                    estadoZip = normalizarEstado(places.get(0).path("state").asText(""));
                    for (JsonNode place : places) {
                        String col = place.path("place name").asText("").trim();
                        if (!col.isEmpty() && col.length() >= 3) {
                            colonias.add(col);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.debug("No se pudo consultar Zippopotam para cp={}: {}", cp, e.getMessage());
        }

        String municipio = "";
        String estadoNom = "";
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set("User-Agent", "PuntoRedPlataforma/1.0");
            ResponseEntity<String> nomResp = restTemplate.exchange(
                    String.format(URL_NOMINATIM_MX, cp),
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    String.class
            );
            if (nomResp.getStatusCode().is2xxSuccessful() && nomResp.getBody() != null) {
                JsonNode arr = objectMapper.readTree(nomResp.getBody());
                if (arr.isArray() && !arr.isEmpty()) {
                    JsonNode addr = arr.get(0).path("address");
                    municipio = primerNoVacio(
                            addr.path("borough").asText(""),
                            addr.path("county").asText(""),
                            addr.path("city").asText(""),
                            addr.path("town").asText(""),
                            addr.path("municipality").asText("")
                    );
                    estadoNom = normalizarEstado(addr.path("state").asText(""));
                }
            }
        } catch (Exception e) {
            log.debug("No se pudo consultar Nominatim para cp={}: {}", cp, e.getMessage());
        }

        String estadoFinal = !estadoNom.isEmpty() ? estadoNom : estadoZip;
        if (municipio.isEmpty() && !estadoFinal.isEmpty() && RESPALDO_CP.containsKey(cp)) {
            municipio = RESPALDO_CP.get(cp).getMunicipio();
        }
        if (municipio.isEmpty() && "Ciudad de México".equalsIgnoreCase(estadoFinal)) {
            municipio = "Ciudad de México";
        }

        if (zipOk && !colonias.isEmpty()) {
            List<String> listaColonias = new ArrayList<>(colonias);
            Collections.sort(listaColonias, String.CASE_INSENSITIVE_ORDER);
            CodigoPostalResponse result = new CodigoPostalResponse(
                    0,
                    "Codigo postal encontrado",
                    true,
                    cp,
                    estadoFinal,
                    municipio.isEmpty() ? estadoFinal : municipio,
                    listaColonias,
                    "API_ZIPPOPOTAM_OSM"
            );
            cacheCodigosPostales.put(cp, result);
            return result;
        }

        CodigoPostalResponse localFallback = RESPALDO_CP.get(cp);
        if (localFallback != null) {
            cacheCodigosPostales.put(cp, localFallback);
            return localFallback;
        }

        if (!estadoFinal.isEmpty()) {
            CodigoPostalResponse parcial = new CodigoPostalResponse(
                    0,
                    "Codigo postal encontrado parcialmente; selecciona o ingresa tu colonia",
                    true,
                    cp,
                    estadoFinal,
                    municipio.isEmpty() ? estadoFinal : municipio,
                    Collections.emptyList(),
                    "API_OSM"
            );
            cacheCodigosPostales.put(cp, parcial);
            return parcial;
        }

        return new CodigoPostalResponse(
                1,
                "No se encontraron datos automaticos para el codigo postal " + cp + "; puedes completarlos manualmente.",
                false,
                cp,
                "",
                "",
                Collections.emptyList(),
                "NO_ENCONTRADO"
        );
    }

    private List<String> cargarPaisesDesdeApiYBase() {
        Set<String> set = new LinkedHashSet<>();
        set.add("México");

        try {
            ResponseEntity<String> resp = restTemplate.getForEntity(URL_PAISES_API, String.class);
            if (resp.getStatusCode().is2xxSuccessful() && resp.getBody() != null) {
                JsonNode root = objectMapper.readTree(resp.getBody());
                root.fields().forEachRemaining(entry -> {
                    String code = entry.getKey();
                    String nombre = entry.getValue().asText("").trim();
                    if (code.length() == 2 && !code.startsWith("us-") && !"eu".equals(code) && !"un".equals(code)
                            && !nombre.isEmpty() && nombre.length() <= 60) {
                        set.add(nombre);
                    }
                });
            }
        } catch (Exception e) {
            log.warn("No se pudo obtener catalogo externo de paises, usando respaldo ISO/BD: {}", e.getMessage());
        }

        if (catPaisRepository != null) {
            catPaisRepository.findAll().forEach(p -> {
                if (p.getNombre() != null && !p.getNombre().isBlank()) {
                    set.add(p.getNombre().trim());
                }
            });
        }

        // Complemento garantizado via JVM Locale en espanol por si no hubo red externa
        if (set.size() < 60) {
            Locale esMx = Locale.forLanguageTag("es-MX");
            for (String iso : Locale.getISOCountries()) {
                String nombre = new Locale.Builder().setRegion(iso).build().getDisplayCountry(esMx).trim();
                if (!nombre.isEmpty() && nombre.length() <= 60) {
                    set.add(nombre);
                }
            }
        }

        List<String> ordenados = new ArrayList<>(set);
        ordenados.remove("México");
        Collator collator = Collator.getInstance(Locale.forLanguageTag("es-MX"));
        collator.setStrength(Collator.PRIMARY);
        ordenados.sort(collator);

        List<String> finalList = new ArrayList<>(ordenados.size() + 1);
        finalList.add("México");
        finalList.addAll(ordenados);
        return Collections.unmodifiableList(finalList);
    }

    private List<String> cargarNacionalidades() {
        Set<String> set = new LinkedHashSet<>();
        set.add("Mexicano");
        if (catNacionalidadRepository != null) {
            catNacionalidadRepository.findAll().forEach(n -> {
                if (n.getNombre() != null && !n.getNombre().isBlank()) {
                    set.add(n.getNombre().trim());
                }
            });
        }
        set.addAll(NACIONALIDADES_DEFAULT);

        List<String> rest = new ArrayList<>(set);
        rest.remove("Mexicano");
        Collator collator = Collator.getInstance(Locale.forLanguageTag("es-MX"));
        collator.setStrength(Collator.PRIMARY);
        rest.sort(collator);

        List<String> result = new ArrayList<>(rest.size() + 1);
        result.add("Mexicano");
        result.addAll(rest);
        return Collections.unmodifiableList(result);
    }

    private static String normalizarEstado(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        String key = trimmed.toLowerCase(Locale.ROOT)
                .replace("á", "a")
                .replace("é", "e")
                .replace("í", "i")
                .replace("ó", "o")
                .replace("ú", "u");
        return NORMALIZACION_ESTADOS.getOrDefault(key, trimmed);
    }

    private static String primerNoVacio(String... valores) {
        return Arrays.stream(valores)
                .filter(v -> v != null && !v.isBlank())
                .map(String::trim)
                .findFirst()
                .orElse("");
    }

    public CorreoCheckResponse verificarCorreoDisponible(String rawCorreo) {
        String correo = rawCorreo == null ? "" : rawCorreo.trim().toLowerCase(Locale.ROOT);
        if (correo.isBlank() || !EmailDomainValidator.esCorreoConDominioValido(correo)) {
            return new CorreoCheckResponse(
                    1,
                    "Ingresa un correo electrónico con formato y dominio válido.",
                    correo,
                    false,
                    false
            );
        }

        boolean enClientes = clienteRepository != null
                && (clienteRepository.existsByCorreoIgnoreCase(correo) || clienteRepository.existsByCorreo(correo));

        boolean enUsuarios = false;
        if (usuarioRepository != null && hashUtil != null) {
            enUsuarios = usuarioRepository.findByCorreoHash(hashUtil.sha256(correo)).isPresent();
        }

        boolean registrado = enClientes || enUsuarios;
        if (registrado) {
            return new CorreoCheckResponse(
                    0,
                    "Este correo electrónico ya está registrado en la base de datos.",
                    correo,
                    true,
                    false
            );
        }
        return new CorreoCheckResponse(
                0,
                "Correo electrónico disponible.",
                correo,
                false,
                true
        );
    }
}
