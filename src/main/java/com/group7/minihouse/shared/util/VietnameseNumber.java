package com.group7.minihouse.shared.util;

/** Đọc số tiền nguyên bằng chữ tiếng Việt, dùng cho hợp đồng ("Ba triệu năm trăm nghìn đồng"). */
public final class VietnameseNumber {

    private static final String[] DIGITS = {"không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín"};
    private static final String[] UNITS = {"", " nghìn", " triệu", " tỷ", " nghìn tỷ", " triệu tỷ", " tỷ tỷ"};

    private VietnameseNumber() {}

    /** Số nguyên không âm đến hàng nghìn tỷ, viết hoa chữ đầu, không kèm đơn vị tiền. */
    public static String words(long value) {
        if (value < 0) {
            throw new IllegalArgumentException("Chỉ đọc số không âm");
        }
        if (value == 0) {
            return "Không";
        }
        // tách thành các nhóm 3 chữ số, từ nhóm lớn nhất đến nhỏ nhất
        java.util.List<Integer> groups = new java.util.ArrayList<>();
        for (long rest = value; rest > 0; rest /= 1000) {
            groups.add((int) (rest % 1000));
        }
        StringBuilder out = new StringBuilder();
        for (int i = groups.size() - 1; i >= 0; i--) {
            int group = groups.get(i);
            if (group == 0) {
                continue;
            }
            boolean hasHigher = out.length() > 0;
            out.append(hasHigher ? " " : "").append(threeDigits(group, hasHigher));
            out.append(UNITS[i]);
        }
        String text = out.toString().trim();
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String threeDigits(int n, boolean padHundreds) {
        int hundreds = n / 100;
        int tens = n / 10 % 10;
        int unit = n % 10;
        StringBuilder s = new StringBuilder();
        if (hundreds > 0) {
            s.append(DIGITS[hundreds]).append(" trăm");
        } else if (padHundreds && (tens > 0 || unit > 0)) {
            s.append("không trăm");
        }
        if (tens > 1) {
            s.append(s.length() > 0 ? " " : "").append(DIGITS[tens]).append(" mươi");
            if (unit == 1) {
                s.append(" mốt");
            } else if (unit == 5) {
                s.append(" lăm");
            } else if (unit > 0) {
                s.append(" ").append(DIGITS[unit]);
            }
        } else if (tens == 1) {
            s.append(s.length() > 0 ? " " : "").append("mười");
            if (unit == 5) {
                s.append(" lăm");
            } else if (unit > 0) {
                s.append(" ").append(DIGITS[unit]);
            }
        } else if (unit > 0) {
            s.append(s.length() > 0 ? " linh " : "").append(DIGITS[unit]);
        }
        return s.toString();
    }
}
