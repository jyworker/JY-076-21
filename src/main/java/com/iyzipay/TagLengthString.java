package com.iyzipay;

import org.apache.commons.lang3.StringUtils;

public class TagLengthString {

    private static final int TAG_LENGTH = 2;
    private static final int LENGTH_FIELD_LENGTH = 4;
    private static final String LENGTH_PADDING = "0";

    private String merchantName;

    public String getMerchantName() {
        return merchantName;
    }

    public void setMerchantName(String merchantName) {
        this.merchantName = merchantName;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();

        if (StringUtils.isNotBlank(merchantName)) {
            appendTlvField(sb, "00", merchantName);
        }

        return sb.toString();
    }

    private void appendTlvField(StringBuilder sb, String tag, String value) {
        sb.append(tag);
        int length = value.length();
        sb.append(StringUtils.leftPad(String.valueOf(length), LENGTH_FIELD_LENGTH, LENGTH_PADDING));
        sb.append(value);
    }
}
