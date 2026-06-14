package com.iyzipay;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TagLengthStringTest {

    @Test
    public void should_return_empty_string_when_no_fields_set() {
        TagLengthString tlv = new TagLengthString();
        assertEquals("", tlv.toString());
    }

    @Test
    public void should_calculate_length_as_character_count_for_ascii() {
        TagLengthString tlv = new TagLengthString();
        tlv.setMerchantName("hello");

        String result = tlv.toString();

        assertTrue(result.startsWith("00"));
        String lengthStr = result.substring(2, 6);
        assertEquals("0005", lengthStr);
        assertEquals("hello", result.substring(6));
    }

    @Test
    public void should_calculate_length_as_character_count_for_chinese() {
        TagLengthString tlv = new TagLengthString();
        String chineseName = "中文商户名";
        tlv.setMerchantName(chineseName);

        String result = tlv.toString();

        assertTrue(result.startsWith("00"));
        String lengthStr = result.substring(2, 6);
        assertEquals("0005", lengthStr);
        assertEquals(chineseName, result.substring(6));
    }

    @Test
    public void should_calculate_length_as_character_count_for_mixed_content() {
        TagLengthString tlv = new TagLengthString();
        String mixedName = "商户ABC123";
        tlv.setMerchantName(mixedName);

        String result = tlv.toString();

        assertTrue(result.startsWith("00"));
        String lengthStr = result.substring(2, 6);
        assertEquals("0008", lengthStr);
        assertEquals(mixedName, result.substring(6));
    }

    @Test
    public void should_not_use_byte_length_for_multibyte_characters() {
        TagLengthString tlv = new TagLengthString();
        String chineseName = "中文";
        tlv.setMerchantName(chineseName);

        String result = tlv.toString();
        String lengthStr = result.substring(2, 6);

        int charLength = chineseName.length();
        int byteLength;
        try {
            byteLength = chineseName.getBytes("UTF-8").length;
        } catch (Exception e) {
            byteLength = -1;
        }

        assertEquals("000" + charLength, lengthStr);
        assertTrue(byteLength > charLength);
    }
}
