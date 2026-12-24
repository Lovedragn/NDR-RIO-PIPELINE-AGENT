package com.dellivery.conversation;

public enum Language {
    EN("en", "English"),
    HI("hi", "Hindi"),
    TA("ta", "Tamil");

    private final String code;
    private final String label;

    Language(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() { return code; }
    public String getLabel() { return label; }

    public static Language fromCode(String code) {
        if (code == null) return EN;
        String normalized = code.trim().toLowerCase();
        return switch (normalized) {
            case "hi", "hindi", "hinglish", "hi-en", "en-hi" -> HI;
            case "ta", "tamil" -> TA;
            default -> EN;
        };
    }
}
