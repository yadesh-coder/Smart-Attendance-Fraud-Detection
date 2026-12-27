package com.smartattendance.faculty.controller;

import com.smartattendance.faculty.dto.FacultyResponse;
import com.smartattendance.faculty.dto.UpdateFacultyProfileRequest;
import com.smartattendance.faculty.service.FacultyService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/faculty")
@PreAuthorize("hasRole('FACULTY')")
public class FacultyProfileController {

    private final FacultyService facultyService;

    public FacultyProfileController(FacultyService facultyService) {
        this.facultyService = facultyService;
    }

    @GetMapping("/profile")
    public ResponseEntity<FacultyResponse> getProfile() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
            return ResponseEntity.status(401).build();
        }
        String email = (String) authentication.getPrincipal();
        FacultyResponse profile = facultyService.getFacultyProfile(email);
        return ResponseEntity.ok(profile);
    }

    @PutMapping("/profile")
    public ResponseEntity<FacultyResponse> updateProfile(
            @RequestBody UpdateFacultyProfileRequest request,
            @RequestHeader(value = "Authorization", required = false) String bearerToken) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
            return ResponseEntity.status(401).build();
        }
        String email = (String) authentication.getPrincipal();
        FacultyResponse updated = facultyService.updateOwnProfile(email, request, bearerToken);
        return ResponseEntity.ok(updated);
    }
}
