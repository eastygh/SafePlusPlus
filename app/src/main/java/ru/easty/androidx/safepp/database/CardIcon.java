package ru.easty.androidx.safepp.database;

import java.util.Locale;

public enum CardIcon {
    ACCOUNTS, AIRPLANE, BAG, BANK, BANK2, BOOKS, BOY, CALENDAR,
    CAR, CART, CASE, CASE2, CASE3, CAT, CERTIFICATE, CERTIFICATE2,
    CHAT, CLIP, CONSOLE, CONSOLE2, CREDITCARD, CREDITCARDS, DATABASE, DICES,
    DOG, EXTHDD, EXTHDD2, EXTSTORAGE, EXTSTORAGE2, FAMILY, FAVOURITE, FILM,
    FLASH, FOLDER, FOLDER2, FOOD, FOOD2, GIFT, GIRL, HEADPHONES,
    HOME, ICQ, IMAGE, INSTALL, INSTALL2, INSURANCE, LAMP, LOCK,
    LOCK2, LOVE, LOVE2, MAIL, MAIL2, MAIL3, MAN, MAP,
    MEDICAL, MEDICAL2, MESSENGER, MFU, MICROPHONE, MISC, MONEY, NOTE,
    NOTEBOOK, PASSPORT, PHONE, PHONE2, PHOTO, PHYSICAL, PLACE, SAFE,
    SCANNER, SECURITY, SERVER, SERVER2, STOCK, STRAWBERRIES, SYSMONITOR, TEXT,
    TICKETS, VIDEOCAMERA, WEB, WEB2, WEBCAM, WEBCAM2, WEBMONEY, WIFI,
    WIRELESS, WOMAN;

    public String key() { return name().toLowerCase(Locale.ROOT); }

    public static CardIcon named(String name) {
        if (name == null || name.length() > 64) return null;
        String key = name.strip().toLowerCase(Locale.ROOT);
        if (key.startsWith("icons_")) key = key.substring(6);
        if (key.endsWith(".png")) key = key.substring(0, key.length() - 4);
        for (CardIcon icon : values()) if (icon.key().equals(key)) return icon;
        return null;
    }

    public static CardIcon forTemplate(String template) {
        return switch (template) {
            case "LOGIN" -> LOCK;
            case "PAYMENT" -> CREDITCARD;
            case "ACCOUNT" -> BANK;
            case "PASSPORT" -> PASSPORT;
            case "NOTE" -> NOTE;
            default -> MISC;
        };
    }
}
