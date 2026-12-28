package ru.easty.androidx.safepp;

import android.widget.TextView;
import ru.easty.androidx.safepp.database.CardIcon;

final class CardIcons {
    private CardIcons() {}

    static int resource(CardIcon icon) {
        return switch (icon) {
            case ACCOUNTS -> R.drawable.card_accounts;
            case AIRPLANE -> R.drawable.card_airplane;
            case BAG -> R.drawable.card_bag;
            case BANK -> R.drawable.card_bank;
            case BANK2 -> R.drawable.card_bank2;
            case BOOKS -> R.drawable.card_books;
            case BOY -> R.drawable.card_boy;
            case CALENDAR -> R.drawable.card_calendar;
            case CAR -> R.drawable.card_car;
            case CART -> R.drawable.card_cart;
            case CASE -> R.drawable.card_case;
            case CASE2 -> R.drawable.card_case2;
            case CASE3 -> R.drawable.card_case3;
            case CAT -> R.drawable.card_cat;
            case CERTIFICATE -> R.drawable.card_certificate;
            case CERTIFICATE2 -> R.drawable.card_certificate2;
            case CHAT -> R.drawable.card_chat;
            case CLIP -> R.drawable.card_clip;
            case CONSOLE -> R.drawable.card_console;
            case CONSOLE2 -> R.drawable.card_console2;
            case CREDITCARD -> R.drawable.card_creditcard;
            case CREDITCARDS -> R.drawable.card_creditcards;
            case DATABASE -> R.drawable.card_database;
            case DICES -> R.drawable.card_dices;
            case DOG -> R.drawable.card_dog;
            case EXTHDD -> R.drawable.card_exthdd;
            case EXTHDD2 -> R.drawable.card_exthdd2;
            case EXTSTORAGE -> R.drawable.card_extstorage;
            case EXTSTORAGE2 -> R.drawable.card_extstorage2;
            case FAMILY -> R.drawable.card_family;
            case FAVOURITE -> R.drawable.card_favourite;
            case FILM -> R.drawable.card_film;
            case FLASH -> R.drawable.card_flash;
            case FOLDER -> R.drawable.card_folder;
            case FOLDER2 -> R.drawable.card_folder2;
            case FOOD -> R.drawable.card_food;
            case FOOD2 -> R.drawable.card_food2;
            case GIFT -> R.drawable.card_gift;
            case GIRL -> R.drawable.card_girl;
            case HEADPHONES -> R.drawable.card_headphones;
            case HOME -> R.drawable.card_home;
            case ICQ -> R.drawable.card_icq;
            case IMAGE -> R.drawable.card_image;
            case INSTALL -> R.drawable.card_install;
            case INSTALL2 -> R.drawable.card_install2;
            case INSURANCE -> R.drawable.card_insurance;
            case LAMP -> R.drawable.card_lamp;
            case LOCK -> R.drawable.card_lock;
            case LOCK2 -> R.drawable.card_lock2;
            case LOVE -> R.drawable.card_love;
            case LOVE2 -> R.drawable.card_love2;
            case MAIL -> R.drawable.card_mail;
            case MAIL2 -> R.drawable.card_mail2;
            case MAIL3 -> R.drawable.card_mail3;
            case MAN -> R.drawable.card_man;
            case MAP -> R.drawable.card_map;
            case MEDICAL -> R.drawable.card_medical;
            case MEDICAL2 -> R.drawable.card_medical2;
            case MESSENGER -> R.drawable.card_messenger;
            case MFU -> R.drawable.card_mfu;
            case MICROPHONE -> R.drawable.card_microphone;
            case MISC -> R.drawable.card_misc;
            case MONEY -> R.drawable.card_money;
            case NOTE -> R.drawable.card_note;
            case NOTEBOOK -> R.drawable.card_notebook;
            case PASSPORT -> R.drawable.card_passport;
            case PHONE -> R.drawable.card_phone;
            case PHONE2 -> R.drawable.card_phone2;
            case PHOTO -> R.drawable.card_photo;
            case PHYSICAL -> R.drawable.card_physical;
            case PLACE -> R.drawable.card_place;
            case SAFE -> R.drawable.card_safe;
            case SCANNER -> R.drawable.card_scanner;
            case SECURITY -> R.drawable.card_security;
            case SERVER -> R.drawable.card_server;
            case SERVER2 -> R.drawable.card_server2;
            case STOCK -> R.drawable.card_stock;
            case STRAWBERRIES -> R.drawable.card_strawberries;
            case SYSMONITOR -> R.drawable.card_sysmonitor;
            case TEXT -> R.drawable.card_text;
            case TICKETS -> R.drawable.card_tickets;
            case VIDEOCAMERA -> R.drawable.card_videocamera;
            case WEB -> R.drawable.card_web;
            case WEB2 -> R.drawable.card_web2;
            case WEBCAM -> R.drawable.card_webcam;
            case WEBCAM2 -> R.drawable.card_webcam2;
            case WEBMONEY -> R.drawable.card_webmoney;
            case WIFI -> R.drawable.card_wifi;
            case WIRELESS -> R.drawable.card_wireless;
            case WOMAN -> R.drawable.card_woman;
        };
    }

    static int resolve(String template, String key) {
        CardIcon choice = CardIcon.named(key);
        return resource(choice == null ? CardIcon.forTemplate(template) : choice);
    }

    static void show(TextView view, String template, String key) {
        var icon = view.getContext().getDrawable(resolve(template, key));
        int size = Math.round(28 * view.getResources().getDisplayMetrics().density);
        icon.setBounds(0, 0, size, size);
        view.setCompoundDrawablesRelative(icon, null, null, null);
    }
}
