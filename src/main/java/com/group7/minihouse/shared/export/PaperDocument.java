package com.group7.minihouse.shared.export;

import java.util.ArrayList;
import java.util.List;

/**
 * Văn bản có cấu trúc (hợp đồng...) dùng chung cho bản PDF và khung xem trước trên màn hình, để hai nơi luôn khớp nhau.
 * {@code field} là khóa của ô nhập đã sinh ra dòng đó (để giao diện làm sáng dòng khi ô đổi); null nếu không gắn ô nào.
 */
public record PaperDocument(List<Block> blocks) {

    public enum Kind {
        /** Quốc hiệu và tiêu ngữ: hai dòng căn giữa, kèm đường kẻ. */
        NATIONAL_HEADER,
        /** Tên văn bản, căn giữa, in đậm, chữ lớn. */
        TITLE,
        /** Dòng phụ căn giữa (số hợp đồng...). */
        SUBTITLE,
        /** Tiêu đề Điều, in đậm. */
        HEADING,
        /** Tiêu đề bên trong một Điều hoặc tên bên (BÊN CHO THUÊ...), in đậm. */
        PARTY,
        /** Khoản có số đứng đầu in đậm, ví dụ "3.3." */
        CLAUSE,
        /** Đoạn văn thường. */
        TEXT,
        /** Dòng gạch đầu dòng, thụt vào. */
        BULLET,
        /** Dòng nghiêng (ghi chú). */
        NOTE,
        /** Khối chữ ký hai bên: lead/text là bên trái, leadRight/textRight là bên phải. */
        SIGNATURES
    }

    public record Block(Kind kind, String lead, String text, String field, String leadRight, String textRight) {}

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final List<Block> blocks = new ArrayList<>();

        public Builder nationalHeader() {
            blocks.add(new Block(Kind.NATIONAL_HEADER, null, null, null, null, null));
            return this;
        }

        public Builder title(String text) {
            blocks.add(new Block(Kind.TITLE, null, text, null, null, null));
            return this;
        }

        public Builder subtitle(String text) {
            blocks.add(new Block(Kind.SUBTITLE, null, text, null, null, null));
            return this;
        }

        public Builder heading(String text) {
            blocks.add(new Block(Kind.HEADING, null, text, null, null, null));
            return this;
        }

        public Builder party(String text) {
            blocks.add(new Block(Kind.PARTY, null, text, null, null, null));
            return this;
        }

        public Builder clause(String lead, String text, String field) {
            blocks.add(new Block(Kind.CLAUSE, lead, text, field, null, null));
            return this;
        }

        public Builder text(String text, String field) {
            blocks.add(new Block(Kind.TEXT, null, text, field, null, null));
            return this;
        }

        public Builder bullet(String text, String field) {
            blocks.add(new Block(Kind.BULLET, null, text, field, null, null));
            return this;
        }

        public Builder note(String text) {
            blocks.add(new Block(Kind.NOTE, null, text, null, null, null));
            return this;
        }

        public Builder signatures(String leftTitle, String leftName, String rightTitle, String rightName) {
            blocks.add(new Block(Kind.SIGNATURES, leftTitle, leftName, null, rightTitle, rightName));
            return this;
        }

        public PaperDocument build() {
            return new PaperDocument(List.copyOf(blocks));
        }
    }
}
