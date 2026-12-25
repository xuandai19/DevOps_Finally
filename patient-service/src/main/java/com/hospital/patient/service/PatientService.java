package com.hospital.patient.service;

import com.hospital.common.dto.PageResponse;
import com.hospital.common.error.BusinessException;
import com.hospital.patient.domain.Patient;
import com.hospital.patient.dto.PatientRequest;
import com.hospital.patient.dto.PatientResponse;
import com.hospital.patient.repository.PatientRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientService {

    private static final Logger LOG = LoggerFactory.getLogger(PatientService.class);

    private final PatientRepository repository;

    public PatientService(PatientRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public PatientResponse create(PatientRequest request) {
        if (repository.existsByPhone(request.phone())) {
            throw phoneExists();
        }
        String code = String.format("BN%08d", repository.nextCodeValue());
        Patient patient = new Patient(code, request.fullName(), request.dateOfBirth(), request.gender(),
                request.phone(), request.email(), request.address());
        try {
            repository.saveAndFlush(patient);
        } catch (DataIntegrityViolationException ex) {
            throw phoneExists();
        }
        // Chỉ log mã/ID, không log họ tên hay số điện thoại (dữ liệu cá nhân).
        LOG.info("patient_created patientId={} code={}", patient.getId(), code);
        return PatientResponse.from(patient);
    }

    @Transactional(readOnly = true)
    public PatientResponse get(UUID id) {
        return PatientResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<PatientResponse> list(String keyword, int page, int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Patient> result = (keyword == null || keyword.isBlank())
                ? repository.findAll(pageRequest)
                : repository.search(keyword.trim(), pageRequest);
        return PageResponse.of(result, PatientResponse::from);
    }

    /** Danh sách của một bệnh nhân chỉ gồm chính hồ sơ của họ. */
    @Transactional(readOnly = true)
    public PageResponse<PatientResponse> listOwn(UUID patientId, int page, int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        List<Patient> own = repository.findById(patientId).map(List::of).orElseGet(List::of);
        List<Patient> content = pageRequest.getPageNumber() == 0 ? own : List.of();
        return PageResponse.of(new PageImpl<>(content, pageRequest, own.size()), PatientResponse::from);
    }

    @Transactional
    public PatientResponse update(UUID id, PatientRequest request) {
        Patient patient = find(id);
        if (repository.existsByPhoneAndIdNot(request.phone(), id)) {
            throw phoneExists();
        }
        patient.update(request.fullName(), request.dateOfBirth(), request.gender(), request.phone(),
                request.email(), request.address());
        try {
            repository.saveAndFlush(patient);
        } catch (DataIntegrityViolationException ex) {
            throw phoneExists();
        }
        LOG.info("patient_updated patientId={}", id);
        return PatientResponse.from(patient);
    }

    private Patient find(UUID id) {
        return repository.findById(id).orElseThrow(() -> BusinessException.notFound("PATIENT_NOT_FOUND",
                "Không tìm thấy bệnh nhân " + id));
    }

    private static BusinessException phoneExists() {
        return BusinessException.conflict("PATIENT_PHONE_EXISTS", "Số điện thoại đã được đăng ký cho bệnh nhân khác");
    }
}
