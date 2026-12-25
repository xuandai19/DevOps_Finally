package com.hospital.examination.service;

import com.hospital.common.dto.PageResponse;
import com.hospital.common.error.BusinessException;
import com.hospital.common.security.CurrentUser;
import com.hospital.examination.client.AppointmentClient;
import com.hospital.examination.client.AppointmentClient.AppointmentView;
import com.hospital.examination.domain.Examination;
import com.hospital.examination.dto.CreateExaminationRequest;
import com.hospital.examination.dto.ExaminationResponse;
import com.hospital.examination.repository.ExaminationRepository;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExaminationService {

    private static final Set<String> EXAMINABLE = Set.of("BOOKED", "CONFIRMED");

    private final AppointmentClient appointments;
    private final ExaminationWriter writer;
    private final ExaminationRepository repository;
    private final BigDecimal defaultFee;
    private final String currency;

    public ExaminationService(AppointmentClient appointments, ExaminationWriter writer,
                              ExaminationRepository repository,
                              @Value("${app.examination.default-fee}") BigDecimal defaultFee,
                              @Value("${app.examination.currency}") String currency) {
        this.appointments = appointments;
        this.writer = writer;
        this.repository = repository;
        this.defaultFee = defaultFee;
        this.currency = currency;
    }

    /** Gọi REST ngoài transaction; bệnh nhân/bác sĩ lấy từ lịch hẹn, không tin dữ liệu client gửi. */
    public ExaminationResponse record(CreateExaminationRequest request, CurrentUser user) {
        AppointmentView appointment = appointments.get(request.appointmentId());
        user.require(user.isPrivileged() || user.isDoctor(appointment.doctorId()));
        if (!EXAMINABLE.contains(appointment.status())) {
            throw BusinessException.conflict("APPOINTMENT_NOT_EXAMINABLE",
                    "Lịch hẹn đang ở trạng thái " + appointment.status() + " nên không thể ghi nhận khám");
        }
        BigDecimal fee = request.serviceFee() != null ? request.serviceFee() : defaultFee;
        Examination examination = new Examination(appointment.id(), appointment.patientId(),
                appointment.doctorId(), request.symptoms(), request.diagnosis(), request.prescription(), fee,
                currency);
        return ExaminationResponse.from(writer.save(examination));
    }

    @Transactional(readOnly = true)
    public ExaminationResponse get(UUID id) {
        return repository.findById(id).map(ExaminationResponse::from).orElseThrow(
                () -> BusinessException.notFound("EXAMINATION_NOT_FOUND", "Không tìm thấy kết quả khám " + id));
    }

    /** Bắt buộc lọc theo bệnh nhân: không có API liệt kê toàn bộ hồ sơ khám. */
    @Transactional(readOnly = true)
    public PageResponse<ExaminationResponse> listByPatient(UUID patientId, int page, int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "examinedAt"));
        return PageResponse.of(repository.findByPatientId(patientId, pageRequest), ExaminationResponse::from);
    }

    @Transactional(readOnly = true)
    public PageResponse<ExaminationResponse> listByPatientAndDoctor(UUID patientId, UUID doctorId, int page,
                                                                    int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "examinedAt"));
        return PageResponse.of(repository.findByPatientIdAndDoctorId(patientId, doctorId, pageRequest),
                ExaminationResponse::from);
    }
}
