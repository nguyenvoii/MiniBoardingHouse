package com.group7.minihouse.shared.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class VietnameseNumberTest {

    @Test
    void docSoTienPhongThuong() {
        assertEquals("Ba triệu năm trăm nghìn", VietnameseNumber.words(3_500_000));
        assertEquals("Hai triệu tám trăm nghìn", VietnameseNumber.words(2_800_000));
        assertEquals("Một triệu", VietnameseNumber.words(1_000_000));
    }

    @Test
    void docDungLinhMotLamMuoi() {
        assertEquals("Một triệu không trăm năm mươi nghìn", VietnameseNumber.words(1_050_000));
        assertEquals("Một trăm linh năm", VietnameseNumber.words(105));
        assertEquals("Hai mươi mốt", VietnameseNumber.words(21));
        assertEquals("Mười lăm", VietnameseNumber.words(15));
        assertEquals("Ba mươi lăm", VietnameseNumber.words(35));
        assertEquals("Mười", VietnameseNumber.words(10));
    }

    @Test
    void docSoLonVaSoKhong() {
        assertEquals("Không", VietnameseNumber.words(0));
        assertEquals("Một tỷ hai trăm triệu", VietnameseNumber.words(1_200_000_000L));
        assertEquals("Chín nghìn tỷ", VietnameseNumber.words(9_000_000_000_000L));
    }

    @Test
    void soAmBiTuChoi() {
        assertThrows(IllegalArgumentException.class, () -> VietnameseNumber.words(-1));
    }
}
