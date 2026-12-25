package com.hospital.appointment.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.hospital.appointment.dto.SlotView;
import com.hospital.common.error.BusinessException;
import com.hospital.common.http.RemoteCaller;
import com.hospital.common.http.RemoteNotFoundException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.ParameterizedTypeReference;

/** Gọi doctor-service để kiểm tra bác sĩ và lấy khung giờ làm việc. */
public class DoctorClient {

    private static final ParameterizedTypeReference<List<SlotView>> SLOT_LIST = new ParameterizedTypeReference<>() {
    };

    private final RemoteCaller caller;
    private final ZoneId clinicZone;

    public DoctorClient(RemoteCaller caller, ZoneId clinicZone) {
        this.caller = caller;
        this.clinicZone = clinicZone;
    }

    public void requireActiveDoctor(UUID doctorId) {
        DoctorView doctor;
        try {
            doctor = caller.get("/api/doctors/{id}", DoctorView.class, doctorId);
        } catch (RemoteNotFoundException ex) {
            throw BusinessException.unprocessable("DOCTOR_NOT_FOUND", "Không tìm thấy bác sĩ " + doctorId);
        }
        if (doctor == null || !doctor.active()) {
            throw BusinessException.unprocessable("DOCTOR_INACTIVE", "Bác sĩ hiện không nhận lịch khám");
        }
    }

    public List<SlotView> workingSlots(UUID doctorId, LocalDate date) {
        try {
            List<SlotView> slots = caller.get("/api/doctors/{id}/working-slots?date={date}", SLOT_LIST,
                    doctorId, date.toString());
            return slots == null ? List.of() : slots;
        } catch (RemoteNotFoundException ex) {
            throw BusinessException.unprocessable("DOCTOR_NOT_FOUND", "Không tìm thấy bác sĩ " + doctorId);
        }
    }

    /** Tìm khung giờ làm việc bắt đầu đúng tại {@code start}; rỗng nếu ngoài giờ làm việc. */
    public Optional<SlotView> findWorkingSlot(UUID doctorId, Instant start) {
        LocalDate date = start.atZone(clinicZone).toLocalDate();
        return workingSlots(doctorId, date).stream().filter(s -> s.start().equals(start)).findFirst();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoctorView(UUID id, boolean active) {
    }
}
