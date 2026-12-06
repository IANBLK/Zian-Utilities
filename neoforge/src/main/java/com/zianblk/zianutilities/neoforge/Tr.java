package com.zianblk.zianutilities.neoforge;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Texto traducible con el espanol de siempre como respaldo; el cliente lo resuelve con su idioma. */
public final class Tr {
    private static final char MARK = (char) 1, SEP = (char) 31, LABEL = (char) 2, LABEL_SEP = (char) 3;

    private Tr() {}

    public static MutableComponent c(String key, String es, Object... args) {
        MutableComponent text = Component.translatableWithFallback(key, es, args);
        net.minecraft.ChatFormatting color = TrColors.BY_KEY.get(key);
        return color == null ? text : text.withStyle(color);
    }

    /** Solo para pantallas del cliente: resuelve ahora en el idioma del juego. */
    public static String s(String key, String es, Object... args) {
        return c(key, es, args).getString();
    }

    /** Argumento que es el nombre de un campo (su clave de idioma y su espanol): sale en el idioma del lector, no como clave interna. */
    public static String label(String key, String es) {
        return LABEL + key + LABEL_SEP + es;
    }

    private static Object plain(Object arg) {
        return arg instanceof String text && !text.isEmpty() && text.charAt(0) == LABEL ? text.substring(text.indexOf(LABEL_SEP) + 1) : arg;
    }

    /** Texto para viajar en un campo String de red: clave, respaldo en espanol y argumentos. */
    public static String enc(String key, String es, Object... args) {
        StringBuilder out = new StringBuilder().append(MARK).append(key).append(SEP)
            .append(String.format(java.util.Locale.ROOT, es, java.util.Arrays.stream(args).map(Tr::plain).toArray()));
        for (Object arg : args) out.append(SEP).append(arg);
        return out.toString();
    }

    /** Parte pura de dec: {clave, respaldo, args...}, o null si el texto no es un enc valido. */
    public static String[] parse(String text) {
        if (text == null || text.isEmpty() || text.charAt(0) != MARK) return null;
        String[] parts = text.substring(1).split(String.valueOf(SEP), -1);
        return parts.length < 2 || parts[0].isEmpty() ? null : parts;
    }

    /** Lo contrario de enc; el texto sin marca (el de siempre) o mal formado pasa tal cual. */
    public static MutableComponent dec(String text) {
        String[] parts = parse(text);
        if (parts == null) return Component.literal(text == null ? "" : text);
        Object[] args = new Object[parts.length - 2];
        System.arraycopy(parts, 2, args, 0, args.length);
        for (int i = 0; i < args.length; i++)
            if (args[i] instanceof String a && !a.isEmpty() && a.charAt(0) == LABEL && a.indexOf(LABEL_SEP) > 0)
                args[i] = Component.translatableWithFallback(a.substring(1, a.indexOf(LABEL_SEP)), a.substring(a.indexOf(LABEL_SEP) + 1));
        return c(parts[0], parts[1], args);
    }

    public static String decS(String text) {
        return dec(text).getString();
    }

    /** Texto de un error para viajar por red: con clave si es un LocalizedException, si no su mensaje de siempre. */
    public static String errEnc(Throwable error) {
        return error instanceof LocalizedException.Info info ? enc(info.key(), info.es(), info.args()) : error.getMessage();
    }

    /** Componente de un error para el chat del que lo provoca. */
    public static MutableComponent err(Throwable error) {
        return dec(errEnc(error));
    }
}
