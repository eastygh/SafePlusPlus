package ru.easty.androidx.safepp.importer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import java.time.ZoneId;
import java.time.LocalDate;
import ru.easty.androidx.safepp.database.FieldType;
import static org.junit.Assert.*;

public class SafeBoxXmlTest {
    private SafeBoxXml parse(String xml) throws IOException {
        return SafeBoxXml.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
                "Import", "Описание");
    }

    @Test public void hierarchyEmptyFieldsSecretsAndDescriptions() throws IOException {
        String xml = """
                <safebox version="1">
                  <folder title="Работа"><description>Отдел</description>
                    <folder title="Внутри">
                      <card title="Mail"><description>Моя заметка</description>
                        <field title="Логин"/>
                        <field title="Пароль" type="2" hidden="1"><![CDATA[ a<& ]]></field>
                        <field title="url" hidden="false">a&amp;b</field>
                      </card>
                    </folder>
                  </folder>
                  <card title="Root"><field title="PIN" hidden="masked_example">0001</field></card>
                </safebox>
                """;
        SafeBoxXml data = parse(xml);
        assertEquals(3, data.folders.size());
        assertEquals("Отдел", data.folders.get(1).description);
        assertEquals(data.folders.get(1).id, data.folders.get(2).parentId);
        assertEquals(data.folders.get(2).id, data.cards.get(0).folderId);
        assertEquals(data.folders.get(0).id, data.cards.get(1).folderId);
        assertEquals(4, data.fieldCount);
        assertEquals(2, data.hidden);
        assertEquals(1, data.typed);
        assertEquals(2, data.descriptions);
        assertEquals("", data.fields.get(0).value);
        assertEquals(" a<& ", data.fields.get(1).value);
        assertTrue(data.fields.get(1).secret);
        assertEquals("a&b", data.fields.get(2).value);
        assertFalse(data.fields.get(2).secret);
        assertEquals("Моя заметка", data.fields.get(3).value);
        assertTrue(data.fields.get(3).secret);
        assertEquals(3, data.fields.get(3).position);
        assertEquals(0, data.fields.get(4).position);
        assertEquals("0001", data.fields.get(4).value);
        SafeBoxXml second = SafeBoxXml.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_16)),
                "Import", "Description");
        assertNotEquals(data.cards.get(0).id, second.cards.get(0).id);
        assertEquals(data.fields.get(1).value, second.fields.get(1).value);
    }

    @Test public void numericAndCalendarTypesPreserveData() throws Exception {
        SafeBoxXml batch = parse("""
                <root><card title="Card">
                  <field title="Birth" type="DATE" hidden="1">265129032287</field>
                  <field title="Decimal" type="number">-0002,75</field>
                  <field title="Empty" type="date"/>
                  <field title="Invalid" type="date">31.02.2020</field>
                  <field title="Plain">265129032287</field>
                  <field title="Unknown" type="3">2000-02-29</field>
                  <field title="Not a number" type="number">1234 5678</field>
                </card></root>""");
        assertEquals(FieldType.DATE, batch.fields.get(0).type);
        assertTrue(batch.fields.get(0).secret);
        assertEquals(FieldType.NUMBER, batch.fields.get(1).type);
        assertEquals("-0002,75", batch.fields.get(1).value);
        assertEquals("", batch.fields.get(2).value);
        assertEquals(FieldType.DATE, batch.fields.get(2).type);
        assertEquals("31.02.2020", batch.fields.get(3).value);
        assertEquals(FieldType.TEXT, batch.fields.get(3).type);
        assertEquals(1, batch.types.get("date").fallback);
        assertEquals(FieldType.TEXT, batch.fields.get(4).type);
        assertEquals(FieldType.TEXT, batch.fields.get(5).type);
        assertEquals(FieldType.TEXT, batch.fields.get(6).type);
        batch.types.get("3").assign(FieldType.DATE);
        assertEquals(FieldType.DATE, batch.fields.get(5).type);
        batch.types.get("DATE").assign(FieldType.TEXT);
        assertEquals("265129032287", batch.fields.get(0).value);
    }

    @Test public void safeBoxExportTypeNamesAndEmptyFields() throws Exception {
        SafeBoxXml batch = parse("""
                <export><card title="Sample">
                  <field title="Date" type="datetime">946684800000</field>
                  <field title="Empty date" type="datetime"/>
                  <field title="Code" type="numeric" hidden="true">00042</field>
                  <field title="Empty code" type="numeric" hidden="true"/>
                  <field title="Mixed" type="numeric">masked_example</field>
                  <field title="Untyped">946684800000</field>
                </card></export>""");
        assertEquals(0, batch.types.get("datetime").fallback);
        assertEquals(1, batch.types.get("numeric").fallback);
        assertEquals(FieldType.DATE, batch.fields.get(0).type);
        assertEquals(java.time.Instant.ofEpochMilli(946684800000L).atZone(ZoneId.systemDefault())
                .toLocalDate().toString(), batch.fields.get(0).value);
        assertEquals(FieldType.DATE, batch.fields.get(1).type);
        assertEquals("", batch.fields.get(1).value);
        assertEquals(FieldType.NUMBER, batch.fields.get(2).type);
        assertEquals("00042", batch.fields.get(2).value);
        assertTrue(batch.fields.get(2).secret);
        assertEquals(FieldType.NUMBER, batch.fields.get(3).type);
        assertTrue(batch.fields.get(3).secret);
        assertEquals("", batch.fields.get(3).value);
        assertEquals(FieldType.TEXT, batch.fields.get(4).type);
        assertEquals("masked_example", batch.fields.get(4).value);
        assertEquals(FieldType.TEXT, batch.fields.get(5).type);
    }

    @Test public void expiryConversionIsExplicit() throws IOException {
        var batch = parse("""
                <export><card title="Card">
                  <field title="Срок действия" type="datetime" hidden="true">31.01.2027</field>
                  <field title="Empty" type="datetime"/>
                  <field title="Expires" type="expiry">01/27</field>
                  <field title="Invalid" type="expiry">13/27</field>
                </card></export>""");
        var dates = batch.types.get("datetime");
        assertEquals(FieldType.DATE, batch.fields.get(0).type);
        assertEquals("2027-01-31", batch.fields.get(0).value);
        assertEquals(FieldType.EXPIRY, batch.fields.get(2).type);
        assertEquals(FieldType.TEXT, batch.fields.get(3).type);
        assertEquals(1, batch.types.get("expiry").fallback);
        dates.assign(FieldType.EXPIRY);
        assertEquals("01/27", batch.fields.get(0).value);
        assertTrue(batch.fields.get(0).secret);
        assertEquals("", batch.fields.get(1).value);
        dates.assign(FieldType.DATE);
        assertEquals("2027-01-31", batch.fields.get(0).value);
        ZoneId zone = ZoneId.of("UTC");
        assertEquals("01/27", FieldType.expiry("2027-01-31", FieldType.DATE, zone));
        assertEquals("01/70", FieldType.expiry("0", FieldType.DATE, zone));
        assertEquals("01/27", FieldType.expiry("0127", FieldType.TEXT, zone));
        assertNull(FieldType.expiry("0", FieldType.NUMBER, zone));
        assertTrue(FieldType.EXPIRY.valid("12/00"));
        for (String invalid : new String[]{"00/27", "13/27", "1/27", "01/2027", "0127"}) {
            assertFalse(FieldType.EXPIRY.valid(invalid));
        }
    }

    @Test public void importedIconsPreferKnownNamesAndNeverInspectValues() throws IOException {
        var batch = parse("""
                <export>
                  <card title="A" icon="icons_car.png"><field title="CVV"/></card>
                  <card title="B" iconId="45"><field title="Номер карты"/></card>
                  <card title="C"><field title="Логин"/><field title="Пароль"/></card>
                  <card title="D" icon="../../car"><field title="X">Номер карты</field></card>
                  <card title="E"><field title="SSID"/></card>
                  <card title="F"><field title="Номер счёта"/></card>
                  <card title="G"><field title="Passport number"/></card>
                </export>""");
        assertEquals(1, batch.explicitIcons);
        assertEquals(5, batch.suggestedIcons);
        String[] expected = {"car", "creditcard", "lock", null, "wifi", "bank", "passport"};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], batch.cards.get(i).icon);
            assertEquals("CUSTOM", batch.cards.get(i).template);
        }
    }

    @Test public void rootImportOnlyRemovesSyntheticContainer() throws IOException {
        var batch = parse("""
                <export>
                  <card title="A" icon="car"><field title="X">42</field></card>
                  <folder title="Top"><description>info</description><folder title="Child">
                    <card title="B"><field title="X"/></card>
                  </folder></folder>
                </export>""");
        var root = batch.rows(true);
        assertEquals(2, root.folders().size());
        assertNull(root.folders().get(0).parentId);
        assertEquals("info", root.folders().get(0).description);
        assertEquals(root.folders().get(0).id, root.folders().get(1).parentId);
        assertEquals(root.folders().get(1).id, root.cards().get(1).folderId);
        assertNull(root.cards().get(0).folderId);
        assertEquals("car", root.cards().get(0).icon);
        assertEquals(batch.fields.get(0).cardId, root.cards().get(0).id);
        var wrapped = batch.rows(false);
        assertEquals(3, wrapped.folders().size());
        assertEquals(wrapped.folders().get(0).id, wrapped.cards().get(0).folderId);
        assertEquals(wrapped.folders().get(0).id, wrapped.folders().get(1).parentId);
    }

    @Test public void datesAndNumbers() {
        ZoneId zone = ZoneId.of("Europe/Moscow");
        assertEquals(LocalDate.of(1978, 5, 27), FieldType.date("265129032287", zone));
        assertEquals(LocalDate.of(1969, 12, 31), FieldType.date("-86400000", zone));
        assertEquals(LocalDate.of(2000, 2, 29), FieldType.date("29.02.2000", zone));
        assertNull(FieldType.date("29.02.1900", zone));
        assertTrue(FieldType.DATE.valid("1978-05-27"));
        assertFalse(FieldType.DATE.valid("265129032287"));
        assertEquals("27.05.1978", FieldType.DATE.display("1978-05-27", java.util.Locale.forLanguageTag("ru")));
        for (String value : new String[]{"", "001", "-00.03", "+57,123", "12345678901234567890123"}) {
            assertTrue(FieldType.NUMBER.valid(value));
        }
        for (String value : new String[]{"--", "1,2.3", "12a", "1.", " 0 "}) {
            assertFalse(FieldType.NUMBER.valid(value));
        }
    }

    @Test public void rejectsUnsafeUnsupportedAndIncompleteXml() {
        for (String xml : new String[]{
                "<!DOCTYPE x [<!ENTITY file SYSTEM 'file:///missing'>]><x><folder title='f'/></x>",
                "<root><field title='bad'/></root>",
                "<root><folder title='ok'/><attachment/></root>",
                "<root><folder title='ok'/><card title='bad'></root>",
                "<root><card title='empty'/></root>",
                "<root><folder/></root>", "<root/>"}) {
            assertThrows(IOException.class, () -> parse(xml));
        }
    }
}
