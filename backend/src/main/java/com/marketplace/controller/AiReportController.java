package com.marketplace.controller;

import com.marketplace.dto.AiReport;
import com.marketplace.service.AiReportService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AiReportController {
    private final AiReportService service;

    public AiReportController(AiReportService service) { this.service = service; }

    @GetMapping("/api/v1/admin/ai")
    public AiReport report() { return service.report(); }
}
