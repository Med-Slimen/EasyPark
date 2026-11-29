package com.slimene.easypark.utils;

import java.util.Calendar;

public class CardValidator {

    public static boolean isValidLuhn(String cardNumber) {
        if (cardNumber == null || cardNumber.isEmpty()) return false;
        String clean = cardNumber.replaceAll("\\s+", "");
        return clean.length() >= 4 && clean.matches("\\d+");
    }

    public static boolean isValidExpiry(String expiry) {
        if (expiry == null || !expiry.matches("^(0[1-9]|1[0-2])\\/([0-9]{2})$")) {
            return false;
        }
        String[] parts = expiry.split("/");
        int month = Integer.parseInt(parts[0]);
        int year = Integer.parseInt("20" + parts[1]);

        Calendar cal = Calendar.getInstance();
        int currentYear = cal.get(Calendar.YEAR);
        int currentMonth = cal.get(Calendar.MONTH) + 1; // 1-12

        if (year < currentYear) return false;
        if (year == currentYear && month < currentMonth) return false;
        return true;
    }

    public static boolean isAmex(String cardNumber) {
        if (cardNumber == null) return false;
        String clean = cardNumber.replaceAll("\\s+", "");
        return clean.startsWith("34") || clean.startsWith("37");
    }

    public static boolean isValidCvv(String cvv) {
        return cvv != null && cvv.matches("\\d{3}");
    }

    public static boolean isValidCvv(String cardNumber, String cvv) {
        return isValidCvv(cvv);
    }
}
