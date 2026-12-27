package com.marketplace.controller;

import com.marketplace.dto.Overview.Home;
import com.marketplace.service.OverviewService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class OverviewController {
    private final OverviewService service;
    public OverviewController(OverviewService service) { this.service = service; }

    @GetMapping("/home")
    public Home home() { return service.home(); }
}
