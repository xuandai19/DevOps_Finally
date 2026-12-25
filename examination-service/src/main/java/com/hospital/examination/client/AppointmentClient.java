package com.hospital.examination.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.hospital.common.error.BusinessException;
import com.hospital.common.http.RemoteCaller;
import com.hospital.common.http.RemoteNotFoundException;
import java.util.UUID;

/** Gọi appointment-service để xác thực lịch hẹn và lấy patientId/doctorId đáng tin cậy. */
public class AppointmentClient {

    private final RemoteCaller caller;

    public AppointmentClient(RemoteCaller caller) {
        this.caller = caller;
    }

    public AppointmentView get(UUID appointmentId) {
        try {
            AppointmentView view = caller.get("/api/appointments/{id}", AppointmentView.class, appointmentId);
            if (view == null) {
                throw BusinessException.unprocessable("APPOINTMENT_NOT_FOUND", "Không tìm thấy lịch hẹn");
            }
            return view;
        } catch (RemoteNotFoundException ex) {
            throw BusinessException.unprocessable("APPOINTMENT_NOT_FOUND",
                    "Không tìm thấy lịch hẹn " + appointmentId);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AppointmentView(UUID id, UUID patientId, UUID doctorId, String status) {
    }
}
