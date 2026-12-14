package edu.upb.optifacotry.service;

import edu.upb.optifacotry.service.exception.InvalidRequestException;

import java.util.regex.Pattern;

final class TextoVisible {
    private static final Pattern CARACTER_VISIBLE = Pattern.compile(
            "[^\\p{Z}\\p{C}\\p{M}\\x{115F}\\x{1160}\\x{2800}\\x{3164}\\x{FFA0}]");

    private TextoVisible() {
    }

    static String exigir(String texto, String campo) {
        String normalizado = texto == null ? "" : texto.strip();
        if (!tieneContenido(normalizado)) {
            throw new InvalidRequestException("El campo " + campo + " debe contener texto visible.");
        }
        return normalizado;
    }

    static boolean tieneContenido(String texto) {
        return texto != null && CARACTER_VISIBLE.matcher(texto).find();
    }
}
