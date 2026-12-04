package com.group7.minihouse.shared.util;

import java.util.regex.Pattern;

/** Kiem tra so dien thoai di dong Viet Nam: 0 hoac +84, dau so 3/5/7/8/9, tong 10 so. */
public final class PhoneNumbers {

    public static final String MESSAGE =
            "Số điện thoại không hợp lệ: cần số di động Việt Nam 10 số (03x, 05x, 07x, 08x, 09x) hoặc +84, không có dấu cách";

    // shortcut: chi nhan di dong VN, khong nhan so ban/quoc te; mo rong khi co khach nuoc ngoai.
    private static final Pattern VN_MOBILE = Pattern.compile("(?:\\+84|0)[35789][0-9]{8}");

    private PhoneNumbers() {
    }

    public static boolean isValid(String phone) {
        return phone != null && VN_MOBILE.matcher(phone).matches();
    }
}
