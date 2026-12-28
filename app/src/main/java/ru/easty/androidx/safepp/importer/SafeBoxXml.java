package ru.easty.androidx.safepp.importer;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.time.LocalDate;
import java.time.ZoneId;
import ru.easty.androidx.safepp.database.FieldType;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;
import ru.easty.androidx.safepp.database.Card;
import ru.easty.androidx.safepp.database.CardIcon;
import ru.easty.androidx.safepp.database.CardField;
import ru.easty.androidx.safepp.database.Folder;

/** Parses a bounded, local SafeBox export. Never send parser diagnostics to logs or UI. */
public final class SafeBoxXml extends DefaultHandler {
    private static final int LIMIT = 8 * 1024 * 1024;
    public final List<Folder> folders = new ArrayList<>();
    public final List<Card> cards = new ArrayList<>();
    public final List<CardField> fields = new ArrayList<>();
    public int descriptions, hidden, fieldCount, typed;
    private final String descriptionLabel;
    private final ArrayDeque<Folder> parents = new ArrayDeque<>();
    private Card card;
    public int explicitIcons, suggestedIcons;

    private static String importedIcon(Attributes attributes) {
        for (int i = 0; i < attributes.getLength(); i++) {
            String key = attributes.getQName(i).toLowerCase(Locale.ROOT);
            if (key.equals("icon") || key.equals("iconid") || key.equals("icon_id")) {
                CardIcon icon = CardIcon.named(attributes.getValue(i));
                if (icon != null) return icon.key();
            }
        }
        return null;
    }

    private CardIcon suggestIcon() {
        boolean login = false, password = false;
        CardIcon match = null;
        for (int i = fields.size() - position; i < fields.size(); i++) {
            String name = fields.get(i).label.strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
            switch (name) {
                case "логин", "login", "username", "имя пользователя" -> login = true;
                case "пароль", "password" -> password = true;
                case "номер карты", "номер банковской карты", "card number", "cvv", "cvc", "cvv2", "cvc2" -> {
                    return CardIcon.CREDITCARD;
                }
                case "номер счета", "расчетный счет", "iban", "account number" -> match = CardIcon.BANK;
                case "номер паспорта", "серия и номер паспорта", "passport number" -> match = CardIcon.PASSPORT;
                case "ssid", "wi-fi password", "пароль wi-fi" -> match = CardIcon.WIFI;
            }
        }
        if (match != null) return match;
        return login && password ? CardIcon.LOCK : null;
    }

    private StringBuilder text;
    private String label, description;
    private boolean secret;
    private String sourceType;
    private final ZoneId zone = ZoneId.systemDefault();
    public final Map<String, TypeGroup> types = new LinkedHashMap<>();

    public final class TypeGroup {
        private final Map<Integer, CardField> originals = new LinkedHashMap<>();
        private final FieldType source;
        public FieldType type;
        public int fallback;

        private TypeGroup(String code) {
            source = switch (code.toLowerCase(Locale.ROOT)) {
                case "expiry" -> FieldType.EXPIRY;
                case "date", "datetime", "timestamp", "calendar", "birthday" -> FieldType.DATE;
                case "number", "numeric", "num", "decimal", "integer", "int", "long", "double", "float" -> FieldType.NUMBER;
                default -> FieldType.TEXT;
            };
            type = source;
        }

        public int count() { return originals.size(); }

        public void assign(FieldType next) {
            type = next;
            fallback = 0;
            originals.forEach((index, original) -> {
                CardField result = convert(original, source, next);
                if (result.type != next) fallback++;
                fields.set(index, result);
            });
        }
    }

    private CardField convert(CardField field, FieldType source, FieldType type) {
        String value = field.value;
        if (type == FieldType.TEXT) return field;
        if (type == FieldType.EXPIRY) {
            value = FieldType.expiry(value, source, zone);
            if (value == null) return field;
        }
        if (type == FieldType.NUMBER && !FieldType.numeric(value)) return field;
        if (type == FieldType.DATE && !value.isEmpty()) {
            LocalDate date = FieldType.date(value, zone);
            if (date == null) return field;
            value = date.toString();
        }
        return new CardField(field.cardId, field.position, field.label, value, field.secret, type);
    }

    private void addField() throws SAXException {
        CardField original = new CardField(card.id, position++, label, text.toString(), secret);
        fields.add(original);
        if (sourceType != null && !sourceType.isBlank()) {
            String code = sourceType.strip();
            if (code.length() > 128 || (types.size() >= 32 && !types.containsKey(code))) {
                throw new SAXException();
            }
            TypeGroup group = types.computeIfAbsent(code, TypeGroup::new);
            group.originals.put(fields.size() - 1, original);
        }
    }
    private int depth, position, elements;

    private SafeBoxXml(String container, String descriptionLabel) {
        this.descriptionLabel = descriptionLabel;
        Folder root = new Folder(uuid(), null, container);
        folders.add(root);
        parents.push(root);
    }

    public record Rows(List<Folder> folders, List<Card> cards) {}

    /** Drop only the synthetic import container. Preserve all original IDs and relationships. */
    public Rows rows(boolean root) {
        if (!root) return new Rows(folders, cards);
        String container = folders.get(0).id;
        List<Folder> directFolders = new ArrayList<>(folders.subList(1, folders.size()));
        List<Card> directCards = new ArrayList<>(cards);
        directFolders.replaceAll(folder -> {
            if (!container.equals(folder.parentId)) return folder;
            Folder top = new Folder(folder.id, null, folder.name);
            top.description = folder.description;
            top.icon = folder.icon;
            return top;
        });
        directCards.replaceAll(card -> container.equals(card.folderId)
                ? new Card(card.id, null, card.title, card.template, card.icon) : card);
        return new Rows(directFolders, directCards);
    }

    private static String uuid() { return UUID.randomUUID().toString(); }

    public static SafeBoxXml read(InputStream input, String container, String descriptionLabel)
            throws IOException {
        byte[] raw = input.readNBytes(LIMIT + 1);
        try {
            if (raw.length < 4 || raw.length > LIMIT) throw new IOException("Invalid XML size");
            Charset charset = StandardCharsets.UTF_8;
            if (raw[0] == -1 && raw[1] == -2 || raw[0] == -2 && raw[1] == -1) {
                charset = StandardCharsets.UTF_16;
            } else if (raw[0] == 0) charset = StandardCharsets.UTF_16BE;
            else if (raw[1] == 0) charset = StandardCharsets.UTF_16LE;
            String xml = charset.newDecoder().decode(ByteBuffer.wrap(raw)).toString();
            if (xml.startsWith("\uFEFF")) xml = xml.substring(1);
            // Check the exact Unicode characters the parser receives before it processes any DTD.
            if (xml.contains("<!DOCTYPE") || xml.indexOf(0) >= 0) throw new IOException("Unsupported XML");
            SafeBoxXml result = new SafeBoxXml(container, descriptionLabel);
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setValidating(false);
            factory.setNamespaceAware(false);
            factory.newSAXParser().parse(new InputSource(new StringReader(xml)), result);
            if (result.elements < 2 || result.depth != 0) throw new IOException("Empty export");
            for (TypeGroup group : result.types.values()) group.assign(group.type);
            return result;
        } catch (SAXException | ParserConfigurationException e) {
            throw new IOException("Invalid SafeBox XML");
        } finally {
            java.util.Arrays.fill(raw, (byte) 0);
        }
    }

    @Override public InputSource resolveEntity(String publicId, String systemId) throws SAXException {
        throw new SAXException();
    }

    private static String title(Attributes attributes) throws SAXException {
        String value = attributes.getValue("title");
        if (value == null || value.isBlank() || value.length() > 4096) throw new SAXException();
        return value;
    }

    @Override public void startElement(String uri, String local, String tag, Attributes attributes)
            throws SAXException {
        if (++depth > 100 || ++elements > 50000 || text != null) throw new SAXException();
        // The anonymizer replaces the export wrapper and its version attribute.
        if (depth == 1) return;
        switch (tag) {
            case "folder" -> {
                if (card != null) throw new SAXException();
                Folder folder = new Folder(uuid(), parents.element().id, title(attributes));
                folders.add(folder);
                parents.push(folder);
            }
            case "card" -> {
                if (card != null) throw new SAXException();
                card = new Card(uuid(), parents.element().id, title(attributes), "CUSTOM", importedIcon(attributes));
                position = 0;
                description = null;
            }
            case "field" -> {
                if (card == null) throw new SAXException();
                label = title(attributes);
                String flag = attributes.getValue("hidden");
                secret = flag != null && !("0".equals(flag) || "false".equalsIgnoreCase(flag));
                sourceType = attributes.getValue("type");
                if (sourceType != null) typed++;
                text = new StringBuilder();
            }
            case "description" -> {
                if (card == null && parents.size() == 1) throw new SAXException();
                if (card == null ? parents.element().description != null : description != null) {
                    throw new SAXException();
                }
                text = new StringBuilder();
            }
            default -> throw new SAXException();
        }
    }

    @Override public void characters(char[] chars, int offset, int length) throws SAXException {
        if (text != null) {
            if (text.length() + length > 512 * 1024) throw new SAXException();
            text.append(chars, offset, length);
        } else {
            for (int i = offset; i < offset + length; i++) {
                if (!Character.isWhitespace(chars[i])) throw new SAXException();
            }
        }
    }

    @Override public void endElement(String uri, String local, String tag) throws SAXException {
        if (--depth == 0) return;
        switch (tag) {
            case "folder" -> parents.pop();
            case "description" -> {
                if (card == null) parents.element().description = text.toString();
                else description = text.toString();
                descriptions++;
                text = null;
            }
            case "field" -> {
                addField();
                fieldCount++;
                if (secret) hidden++;
                text = null;
            }
            case "card" -> {
                if (card.icon != null) explicitIcons++;
                else {
                    CardIcon suggestion = suggestIcon();
                    if (suggestion != null) {
                        card = new Card(card.id, card.folderId, card.title, card.template, suggestion.key());
                        suggestedIcons++;
                    }
                }
                cards.add(card);
                if (description != null) {
                    fields.add(new CardField(card.id, position++, descriptionLabel, description, true));
                }
                if (position == 0) throw new SAXException();
                card = null;
            }
        }
    }
}
