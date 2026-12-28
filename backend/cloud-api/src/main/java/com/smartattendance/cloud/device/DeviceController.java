package com.smartattendance.cloud.device;

import com.smartattendance.cloud.device.DeviceDtos.DeviceSignalRequest;
import com.smartattendance.cloud.device.DeviceDtos.ResetDeviceRequest;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class DeviceController {

    private final DeviceService service;

    public DeviceController(DeviceService service) {
        this.service = service;
    }

    @PostMapping("/api/student/device/enroll")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<Map<String, Object>> enroll(
            @Valid @RequestBody(required = false) DeviceSignalRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.enrollDevice((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @PostMapping("/api/student/device/verify")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<Map<String, Object>> verify(
            @Valid @RequestBody(required = false) DeviceSignalRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.verifyDeviceEndpoint((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @PostMapping("/api/admin/students/{id}/device/reset")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> adminResetDevice(
            @PathVariable long id,
            @Valid @RequestBody ResetDeviceRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.resetStudentDeviceByAdmin((CloudUserPrincipal) auth.getPrincipal(), id, req.reason()));
    }
}
