package com.ratelimiter.config.controller;

import com.ratelimiter.common.dto.RateLimitRule;
import com.ratelimiter.config.service.RuleConfigAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Admin REST API for managing rate limit rules at runtime.
 *
 * All mutating operations persist to MongoDB AND publish a Kafka
 * ConfigChangeEvent, so every gateway instance hot-reloads the change
 * within milliseconds — no deployment needed.
 *
 * Example: add a strict rule for a specific API key:
 *   POST /admin/rules
 *   { "ruleId": "apikey:partner-x", "algorithm": "TOKEN_BUCKET",
 *     "refillRatePerSecond": 10, "burstCapacity": 20, "failOpen": false }
 */
@RestController
@RequestMapping("/admin/rules")
@RequiredArgsConstructor
public class RuleAdminController {

    private final RuleConfigAdminService adminService;

    @GetMapping
    public List<RateLimitRule> listAll() {
        return adminService.findAll();
    }

    @GetMapping("/{ruleId}")
    public ResponseEntity<RateLimitRule> getById(@PathVariable String ruleId) {
        return adminService.findById(ruleId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RateLimitRule create(@Valid @RequestBody RateLimitRule rule) {
        return adminService.upsert(rule);
    }

    @PutMapping("/{ruleId}")
    public RateLimitRule update(@PathVariable String ruleId,
                                @Valid @RequestBody RateLimitRule rule) {
        rule.setRuleId(ruleId);
        return adminService.upsert(rule);
    }

    @DeleteMapping("/{ruleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String ruleId) {
        adminService.delete(ruleId);
    }
}
