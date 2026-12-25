package com.hospital.appointment.config;

import com.hospital.appointment.client.DoctorClient;
import com.hospital.appointment.client.PatientClient;
import com.hospital.common.http.RemoteCallerFactory;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClientsConfig {

    @Bean
    public PatientClient patientClient(RemoteCallerFactory factory,
                                       @Value("${app.clients.patient-url}") String baseUrl) {
        return new PatientClient(factory.create("patient-service", baseUrl));
    }

    @Bean
    public DoctorClient doctorClient(RemoteCallerFactory factory,
                                     @Value("${app.clients.doctor-url}") String baseUrl,
                                     @Value("${app.clinic-zone}") String clinicZone) {
        return new DoctorClient(factory.create("doctor-service", baseUrl), ZoneId.of(clinicZone));
    }
}
