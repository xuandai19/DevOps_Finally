-- Dữ liệu giả lập phục vụ demo (không phải hồ sơ sức khỏe thật).
INSERT INTO patients (id, patient_code, full_name, date_of_birth, gender, phone, email, address) VALUES
    ('aaaaaaaa-0000-4000-8000-000000000001', 'BN00000001', 'Nguyen Van Demo', '1990-05-12', 'MALE',
     '0900000001', 'demo.a@example.test', '1 Duong Gia Lap, Quan 1, TP Demo'),
    ('aaaaaaaa-0000-4000-8000-000000000002', 'BN00000002', 'Tran Thi Mau', '1985-11-30', 'FEMALE',
     '0900000002', 'demo.b@example.test', '2 Duong Gia Lap, Quan 3, TP Demo'),
    ('aaaaaaaa-0000-4000-8000-000000000003', 'BN00000003', 'Le Van Thu Nghiem', '2001-02-20', 'MALE',
     '0900000003', 'demo.c@example.test', '3 Duong Gia Lap, Quan 5, TP Demo')
ON CONFLICT DO NOTHING;
