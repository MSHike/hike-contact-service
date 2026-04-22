package com.hike.contact.controller;

import com.hike.contact.tenant.routing.TenantDataSourceManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
@Tag(name = "Admin", description = "Administrative operations for tenant and cache management")
public class AdminController {

    private final TenantDataSourceManager tenantDataSourceManager;

    @PostMapping("/cache/invalidate/{apiDomain}")
    @Operation(summary = "Invalidate tenant cache", description = "Removes the cached connection config and closes the datasource pool for the specified tenant")
    @ApiResponse(responseCode = "204", description = "Cache invalidated successfully")
    public ResponseEntity<Void> invalidateTenantCache(@PathVariable String apiDomain) {
        log.info("POST /admin/cache/invalidate/{} - invalidating tenant config cache", apiDomain);
        tenantDataSourceManager.invalidateConfig(apiDomain);
        return ResponseEntity.noContent().build();
    }
}
