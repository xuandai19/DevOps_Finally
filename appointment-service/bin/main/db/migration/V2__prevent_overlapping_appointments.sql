-- Chống chồng lấn [slot_start, slot_end) cho bác sĩ và bệnh nhân với lịch đang hiệu lực.
-- Đặt ở V2 (không sửa V1) để DB đã triển khai không bị Flyway báo lệch checksum.
-- btree_gist: trên production phải được superuser tạo trước (deploy/postgres/init-schemas.sh);
-- khi extension đã tồn tại, câu lệnh dưới chỉ in NOTICE.
-- Nếu DB đang có dữ liệu chồng lấn, migration sẽ lỗi và được rollback; xem README mục nâng cấp.
CREATE EXTENSION IF NOT EXISTS btree_gist;

ALTER TABLE appointments ADD CONSTRAINT excl_appointment_doctor_overlap
    EXCLUDE USING gist (doctor_id WITH =, tstzrange(slot_start, slot_end, '[)') WITH &&)
    WHERE (status IN ('BOOKED', 'CONFIRMED'));

ALTER TABLE appointments ADD CONSTRAINT excl_appointment_patient_overlap
    EXCLUDE USING gist (patient_id WITH =, tstzrange(slot_start, slot_end, '[)') WITH &&)
    WHERE (status IN ('BOOKED', 'CONFIRMED'));

-- Hai unique index cũ (chỉ so slot_start) đã được hai ràng buộc trên bao trùm.
DROP INDEX uq_appointment_doctor_slot_active;
DROP INDEX uq_appointment_patient_slot_active;
