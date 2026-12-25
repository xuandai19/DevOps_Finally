package com.hospital.appointment.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.hospital.common.error.BusinessException;
import com.hospital.common.http.RemoteCaller;
import com.hospital.common.http.RemoteNotFoundException;
import java.util.UUID;

/** Gọi patient-service (REST đồng bộ, có timeout + retry có giới hạn). */
public class PatientClient {

    private final RemoteCaller caller;

    public PatientClient(RemoteCaller caller) {
        this.caller = caller;
    }

    public void requireExists(UUID patientId) {
        try {
            caller.get("/api/patients/{id}", PatientView.class, patientId);
        } catch (RemoteNotFoundException ex) {
            throw BusinessException.unprocessable("PATIENT_NOT_FOUND", "Không tìm thấy bệnh nhân " + patientId);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PatientView(UUID id) {
    }
}
