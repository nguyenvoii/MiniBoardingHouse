"""Gộp mọi patch trong db/patch_all.sql (các dòng :r) thành MỘT file SQL thuần để chạy trên máy chủ.

Khác patch_all.sql: không dùng :r (không cần chế độ SQLCMD hay thư mục db/), bỏ mọi dòng USE [tên DB cố định]
(chạy vào CSDL đang chọn), giữ phần KIỂM TRA ở cuối. Chạy lại an toàn nhiều lần.
Dùng:  python db/tools/build_deploy_patch.py
"""
import re
from pathlib import Path

DB = Path(__file__).resolve().parent.parent
USE = re.compile(r"^\s*USE\s+\[[^\]]+\]\s*;?\s*$", re.IGNORECASE)
HEADER = """-- ============================================================================
-- PATCH TONG HOP 01 -> {last}: nang cap CSDL Stayly/MiniBoardingHouse len ban moi nhat.
-- File nay SINH TU DONG bang db/tools/build_deploy_patch.py (khong sua tay).
--
-- TRUOC KHI CHAY (BAT BUOC):
--   1. SAO LUU CSDL (BACKUP DATABASE ... TO DISK = ...). Giu file .bak.
--   2. Chon DUNG CSDL cua ung dung (SSMS: o "Available Databases"; sqlcmd: tham so -d <ten CSDL>).
--      File KHONG co dong USE nen se chay vao CSDL dang chon.
--   3. Dung ung dung (hoac chay luc it nguoi dung) trong luc chay patch.
-- CACH CHAY:
--   SSMS/Azure Data Studio: mo file, chon dung CSDL, bam Execute (khong can che do SQLCMD).
--   Dong lenh: sqlcmd -S <may-chu> -d <ten-CSDL> -U <user> -P <mat-khau> -C -f 65001 -b -I -i patch_tong_hop_01_{last}.sql
--   (-I bat buoc: mot so chi muc co dieu kien can QUOTED_IDENTIFIER ON; -b dung ngay khi co loi)
-- AN TOAN: moi patch chay lai nhieu lan duoc; patch 23 se bao loi va dung neu mot phong dang co 2 hop dong
--   chiem phong cung luc (xu ly tay roi chay lai). Cuoi file in "DU" neu CSDL da day du, hoac liet ke muc con THIEU.
-- ============================================================================
SET NOCOUNT ON;
GO
"""

def inline(name: str) -> str:
    text = (DB / name).read_text(encoding="utf-8-sig")
    lines = [l for l in text.splitlines() if not USE.match(l)]
    return f"-- ===== {name} =====\n" + "\n".join(lines).rstrip() + "\nGO\n"

def main() -> None:
    src = (DB / "patch_all.sql").read_text(encoding="utf-8-sig").splitlines()
    names = [l.split(None, 1)[1].strip() for l in src if l.startswith(":r ")]
    last = re.search(r"patch_(\d+)_", names[-1]).group(1)
    # phần KIỂM TRA: từ dòng "-- KIEM TRA" tới hết file
    start = next(i for i, l in enumerate(src) if l.startswith("-- KIEM TRA"))
    check = "\n".join(l for l in src[start:] if not USE.match(l)).rstrip() + "\n"
    out = HEADER.format(last=last) + "".join(inline(n) for n in names) + "\n" + check
    target = DB / "deploy" / f"patch_tong_hop_01_{last}.sql"
    for old in (DB / "deploy").glob("patch_tong_hop_*.sql"):
        old.unlink()
    target.write_text(out, encoding="utf-8-sig")  # có BOM để SSMS đọc đúng tiếng Việt
    bad = [l for l in out.splitlines() if re.search(r"MiniBoardingHouse(DB|QA)", l) and not l.lstrip().startswith("--")]
    assert not bad, bad[:3]
    print(f"OK {target} ({len(names)} patch, {len(out.splitlines())} dòng)")

if __name__ == "__main__":
    main()
