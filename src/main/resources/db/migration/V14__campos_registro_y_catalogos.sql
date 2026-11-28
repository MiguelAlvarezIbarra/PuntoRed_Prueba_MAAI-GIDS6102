-- =====================================================================
-- V14: Tercer/multiples nombres en clientes y ampliacion de catalogos
--      de paises y nacionalidades para registro internacional.
-- =====================================================================

ALTER TABLE public.clientes
    ADD COLUMN IF NOT EXISTS tercer_nombre TEXT;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_clientes_tercer_nombre'
          AND conrelid = 'public.clientes'::regclass
    ) THEN
        ALTER TABLE public.clientes
            ADD CONSTRAINT chk_clientes_tercer_nombre
                CHECK (tercer_nombre IS NULL OR (char_length(tercer_nombre) >= 3 AND char_length(tercer_nombre) <= 80));
    END IF;
END $$;

INSERT INTO public.cat_paises (nombre) VALUES
('Afganistán'), ('Albania'), ('Alemania'), ('Andorra'), ('Angola'),
('Arabia Saudita'), ('Argelia'), ('Armenia'), ('Australia'), ('Austria'),
('Azerbaiyán'), ('Bangladés'), ('Baréin'), ('Bélgica'), ('Bielorrusia'),
('Bosnia y Herzegovina'), ('Botsuana'), ('Brunéi'), ('Bulgaria'), ('Burkina Faso'),
('Burundi'), ('Bután'), ('Cabo Verde'), ('Camboya'), ('Camerún'),
('Catar'), ('Chad'), ('Chequia'), ('China'), ('Chipre'),
('Ciudad del Vaticano'), ('Comoras'), ('Corea del Norte'), ('Corea del Sur'), ('Costa de Marfil'),
('Croacia'), ('Dinamarca'), ('Egipto'), ('Emiratos Árabes Unidos'), ('Eritrea'),
('Eslovaquia'), ('Eslovenia'), ('España'), ('Estonia'), ('Etiopía'),
('Filipinas'), ('Finlandia'), ('Fiyi'), ('Francia'), ('Gabón'),
('Gambia'), ('Georgia'), ('Ghana'), ('Grecia'), ('Guinea'),
('Guinea Ecuatorial'), ('Guinea-Bisáu'), ('Hungría'), ('India'), ('Indonesia'),
('Irak'), ('Irán'), ('Irlanda'), ('Islandia'), ('Islas Marshall'),
('Islas Salomón'), ('Israel'), ('Italia'), ('Japón'), ('Jordania'),
('Kazajistán'), ('Kenia'), ('Kirguistán'), ('Kiribati'), ('Kuwait'),
('Laos'), ('Lesoto'), ('Letonia'), ('Líbano'), ('Liberia'),
('Libia'), ('Liechtenstein'), ('Lituania'), ('Luxemburgo'), ('Macedonia del Norte'),
('Madagascar'), ('Malasia'), ('Malaui'), ('Maldivas'), ('Malí'),
('Malta'), ('Marruecos'), ('Mauricio'), ('Mauritania'), ('Micronesia'),
('Moldavia'), ('Mónaco'), ('Mongolia'), ('Montenegro'), ('Mozambique'),
('Myanmar'), ('Namibia'), ('Nauru'), ('Nepal'), ('Níger'),
('Nigeria'), ('Noruega'), ('Nueva Zelanda'), ('Omán'), ('Países Bajos'),
('Pakistán'), ('Palaos'), ('Palestina'), ('Papúa Nueva Guinea'), ('Polonia'),
('Portugal'), ('Reino Unido'), ('República Centroafricana'), ('República del Congo'),
('República Democrática del Congo'), ('Ruanda'), ('Rumania'), ('Rusia'), ('Samoa'),
('San Marino'), ('Santo Tomé y Príncipe'), ('Senegal'), ('Serbia'), ('Seychelles'),
('Sierra Leona'), ('Singapur'), ('Siria'), ('Somalia'), ('Sri Lanka'),
('Suazilandia'), ('Sudáfrica'), ('Sudán'), ('Sudán del Sur'), ('Suecia'),
('Suiza'), ('Tailandia'), ('Taiwán'), ('Tanzania'), ('Tayikistán'),
('Timor Oriental'), ('Togo'), ('Tonga'), ('Túnez'), ('Turkmenistán'),
('Turquía'), ('Tuvalu'), ('Ucrania'), ('Uganda'), ('Uzbekistán'),
('Vanuatu'), ('Vietnam'), ('Yemen'), ('Yibuti'), ('Zambia'), ('Zimbabue')
ON CONFLICT (nombre) DO NOTHING;

INSERT INTO public.cat_nacionalidades (nombre) VALUES
('Afgano'), ('Albanés'), ('Alemán'), ('Andorrano'), ('Angoleño'),
('Argelino'), ('Armenio'), ('Australiano'), ('Austríaco'), ('Bangladesí'),
('Belga'), ('Bielorruso'), ('Bosnio'), ('Búlgaro'), ('Camboyano'),
('Camerunés'), ('Catarí'), ('Checo'), ('Chino'), ('Chipriota'),
('Coreano'), ('Croata'), ('Danés'), ('Egipcio'), ('Emiratí'),
('Escocés'), ('Eslovaco'), ('Esloveno'), ('Español'), ('Estonio'),
('Etíope'), ('Filipino'), ('Finlandés'), ('Francés'), ('Galés'),
('Georgiano'), ('Ghanés'), ('Griego'), ('Húngaro'), ('Indio'),
('Indonesio'), ('Iraní'), ('Iraquí'), ('Irlandés'), ('Islandés'),
('Israelí'), ('Italiano'), ('Japonés'), ('Jordano'), ('Kazajo'),
('Keniano'), ('Kuwaití'), ('Letón'), ('Libanés'), ('Libio'),
('Lituano'), ('Luxemburgués'), ('Malasio'), ('Marroquí'), ('Moldavo'),
('Monegasco'), ('Mongol'), ('Nepalí'), ('Nigeriano'), ('Noruego'),
('Neozelandés'), ('Neerlandés'), ('Pakistaní'), ('Palestino'), ('Polaco'),
('Portugués'), ('Británico'), ('Rumano'), ('Ruso'), ('Saudí'),
('Senegalés'), ('Serbio'), ('Singapurense'), ('Sirio'), ('Sudafricano'),
('Sueco'), ('Suizo'), ('Tailandés'), ('Taiwanés'), ('Tanzano'),
('Tunecino'), ('Turco'), ('Ucraniano'), ('Vietnamita'), ('Otra nacionalidad')
ON CONFLICT (nombre) DO NOTHING;
