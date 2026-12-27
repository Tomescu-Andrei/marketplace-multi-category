package com.marketplace.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.dto.AiReport;
import com.marketplace.repository.AiReportRepository;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;

@Service
public class AiReportService {
    private final CurrentUserService current;
    private final AiReportRepository repository;
    private final List<AiReport.Experiment> experiments;

    public AiReportService(CurrentUserService current, AiReportRepository repository, ObjectMapper mapper) throws IOException {
        this.current = current;
        this.repository = repository;
        try (var stream = new ClassPathResource("valuation/evaluation.json").getInputStream()) {
            experiments = mapper.readValue(stream, new TypeReference<>() {});
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AiReport report() {
        if (!current.requireUser().aiAdmin()) throw new AccessDeniedException("AI administrator required");
        return new AiReport(experiments, repository.segments(), repository.recent());
    }
}
