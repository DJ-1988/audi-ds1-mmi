package de.audi.tghu.hmi.view;

public class FontLoader {
    public static String STANDARD_FONT_BOLD = "BOLD";
    public static String STANDARD_FONT_PLAIN = "PLAIN";
    public ATIPFont getATIPFont(String family, int style, int size) { return new ATIPFont(); }
}
