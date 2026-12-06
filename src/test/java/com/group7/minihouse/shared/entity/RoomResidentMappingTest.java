package com.group7.minihouse.shared.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.persistence.Id;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class RoomResidentMappingTest {
    // Lỗi cũ: thêm cột mới chen giữa @Id và residentId làm @Id dính vào cột ngày → API người ở cùng trả 500.
    @Test
    void khoaChinhLaResidentId() {
        var ids = Arrays.stream(RoomResident.class.getDeclaredFields())
                .filter(f -> f.isAnnotationPresent(Id.class)).map(f -> f.getName()).toList();
        assertEquals(java.util.List.of("residentId"), ids);
    }
}
