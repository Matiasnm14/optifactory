package edu.upb.optifacotry.config;

import org.hibernate.type.format.AbstractJsonFormatMapper;
import org.hibernate.type.format.jackson.Jackson3JsonFormatMapper;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JacksonException;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Type;

import static org.hibernate.cfg.MappingSettings.JSON_FORMAT_MAPPER;

@Configuration(proxyBeanMethods = false)
public class JpaJsonConfiguration {

    // Dígitos enteros y decimales de PostgreSQL numeric, más el signo y el punto.
    private static final int MAX_LONGITUD_NUMERO_POSTGRES = 131_072 + 16_383 + 2;

    @Bean
    JsonMapperBuilderCustomizer exactJsonNumbers() {
        return builder -> builder.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    @Bean
    HibernatePropertiesCustomizer jsonFormatMapper(JsonMapper jsonMapper) {
        var serializador = new Jackson3JsonFormatMapper(jsonMapper);
        var fabricaHttp = jsonMapper.tokenStreamFactory();
        var fabricaPersistencia = fabricaHttp.rebuild()
                .streamReadConstraints(fabricaHttp.streamReadConstraints().rebuild()
                        .maxNumberLength(MAX_LONGITUD_NUMERO_POSTGRES).build())
                .build();
        return properties -> properties.put(JSON_FORMAT_MAPPER, new AbstractJsonFormatMapper() {
            @Override
            protected <T> T fromString(CharSequence contenido, Type tipo) {
                var lector = jsonMapper.readerFor(jsonMapper.constructType(tipo));
                try (var parser = fabricaPersistencia.createParser(ObjectReadContext.empty(), contenido.toString())) {
                    return lector.readValue(parser);
                } catch (JacksonException e) {
                    throw new IllegalArgumentException("No se pudo leer el JSON persistido como " + tipo, e);
                }
            }

            @Override
            protected <T> String toString(T valor, Type tipo) {
                return serializador.toString(valor, tipo);
            }
        });
    }
}
