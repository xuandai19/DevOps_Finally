package com.hospital.examination.config;

import com.hospital.common.http.RemoteCallerFactory;
import com.hospital.examination.client.AppointmentClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClientsConfig {

    @Bean
    public AppointmentClient appointmentClient(RemoteCallerFactory factory,
                                               @Value("${app.clients.appointment-url}") String baseUrl) {
        return new AppointmentClient(factory.create("appointment-service", baseUrl));
    }
}
