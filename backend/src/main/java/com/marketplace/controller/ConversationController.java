package com.marketplace.controller;

import com.marketplace.dto.Trading.*;
import com.marketplace.service.ConversationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class ConversationController {
    private final ConversationService service;

    public ConversationController(ConversationService service) { this.service = service; }

    @GetMapping("/sellers/{id}")
    public Profile profile(@PathVariable @Positive long id, @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return service.profile(id, offset);
    }

    @PostMapping("/listings/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public Message start(@PathVariable @Positive long id, @Valid @RequestBody Text text) {
        return service.start(id, text);
    }

    @GetMapping("/conversations")
    public List<ThreadInfo> inbox(@RequestParam(defaultValue = "0") @Min(0) int offset) {
        return service.inbox(offset);
    }

    @GetMapping("/conversations/{id}")
    public ThreadPage messages(@PathVariable @Positive long id, @RequestParam(required = false) @Positive Long before) {
        return service.messages(id, before);
    }

    @PostMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.CREATED)
    public Message reply(@PathVariable @Positive long id, @Valid @RequestBody Text text) {
        return service.reply(id, text);
    }

    @PutMapping("/conversations/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable @Positive long id, @RequestParam @Positive long through) {
        service.read(id, through);
    }
}
