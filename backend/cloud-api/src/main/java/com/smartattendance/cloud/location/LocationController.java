package com.smartattendance.cloud.location;

import com.smartattendance.cloud.location.LocationDtos.LocationVerifyRequest;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/student/location")
@PreAuthorize("hasRole('STUDENT')")
public class LocationController {

    private final LocationService service;

    public LocationController(LocationService service) {
        this.service = service;
    }

    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verify(
            @Valid @RequestBody LocationVerifyRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.verifyLocationEndpoint((CloudUserPrincipal) auth.getPrincipal(), req));
    }
}
