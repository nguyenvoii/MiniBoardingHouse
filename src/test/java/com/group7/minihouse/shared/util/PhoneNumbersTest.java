package com.group7.minihouse.shared.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhoneNumbersTest {

    @Test
    void acceptsVietnamMobile() {
        for (String ok : new String[] {"0901234567", "0912345678", "0321234567", "0521234567", "0771234567",
                "0881234567", "+84901234567"}) {
            assertTrue(PhoneNumbers.isValid(ok), ok);
        }
    }

    @Test
    void rejectsEverythingElse() {
        for (String bad : new String[] {null, "", "123456789", "12345678", "0123456789", "0201234567", "090123456",
                "09012345678", "84901234567", "+0123456789", "+15005550006", "090 123 4567", "090123456a"}) {
            assertFalse(PhoneNumbers.isValid(bad), String.valueOf(bad));
        }
    }
}
