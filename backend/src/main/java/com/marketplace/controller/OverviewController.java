package com.marketplace.controller;

import com.marketplace.dto.Overview.Dashboard;
import com.marketplace.dto.Overview.Home;
import com.marketplace.service.OverviewService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class OverviewController {
    private final OverviewService service;
    public OverviewController(OverviewService service) { this.service = service; }

    @GetMapping("/home")
    public Home home() { return service.home(); }

    @GetMapping("/dashboard")
    public ResponseEntity<Dashboard> dashboard(@RequestParam(defaultValue = "30") @Min(1) @Max(90) int days,
                                              @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.dashboard(days, offset));
    }
}
