package com.group7.minihouse.toan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VietnameseMoneyWordsTest {
    @ParameterizedTest
    @CsvSource({
        "0, Không đồng",
        "1, Một đồng",
        "15, Mười lăm đồng",
        "21, Hai mươi mốt đồng",
        "100, Một trăm đồng",
        "105, Một trăm linh năm đồng",
        "1000, Một nghìn đồng",
        "2590000, Hai triệu năm trăm chín mươi nghìn đồng",
        "1234567890, Một tỷ hai trăm ba mươi bốn triệu năm trăm sáu mươi bảy nghìn tám trăm chín mươi đồng",
        "1000005, Một triệu không trăm linh năm đồng",
        "21.50, Hai mươi mốt phẩy năm đồng",
        "10, Mười đồng",
        "11, Mười một đồng",
        "101, Một trăm linh một đồng",
        "110, Một trăm mười đồng",
        "1001, Một nghìn không trăm linh một đồng",
        "1015, Một nghìn không trăm mười lăm đồng",
        "10000000, Mười triệu đồng",
        "1000000000, Một tỷ đồng"
    })
    void readsExactAmounts(String amount, String expected) {
        assertEquals(expected, VietnameseMoneyWords.read(new BigDecimal(amount)));
    }
}
