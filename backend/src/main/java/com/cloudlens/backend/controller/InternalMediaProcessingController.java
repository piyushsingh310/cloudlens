package com.cloudlens.backend.controller;

import com.cloudlens.backend.dto.ProcessingCallbackResponse;
import com.cloudlens.backend.dto.ProcessingClaimRequest;
import com.cloudlens.backend.dto.ProcessingClaimResponse;
import com.cloudlens.backend.dto.ProcessingFailureRequest;
import com.cloudlens.backend.dto.ProcessingSuccessRequest;
import com.cloudlens.backend.service.MediaProcessingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/media/processing")
public class InternalMediaProcessingController {

    private final MediaProcessingService mediaProcessingService;

    public InternalMediaProcessingController(MediaProcessingService mediaProcessingService) {
        this.mediaProcessingService = mediaProcessingService;
    }

    @PostMapping("/claim")
    public ResponseEntity<ProcessingClaimResponse> claimProcessing(@Valid @RequestBody ProcessingClaimRequest request) {
        ProcessingClaimResponse response = mediaProcessingService.claimProcessing(request);
        if (response.isRetryable()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
        }
        String outcome = response.getOutcome();
        if (MediaProcessingService.OUTCOME_MEDIA_DELETED.equals(outcome)
                || MediaProcessingService.OUTCOME_RESERVATION_EXPIRED.equals(outcome)
                || MediaProcessingService.OUTCOME_CLEANUP_IN_PROGRESS.equals(outcome)) {
            return ResponseEntity.status(HttpStatus.GONE).body(response);
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/complete")
    public ResponseEntity<ProcessingCallbackResponse> completeProcessing(
            @Valid @RequestBody ProcessingSuccessRequest request) {
        return ResponseEntity.ok(mediaProcessingService.completeProcessing(request));
    }

    @PostMapping("/fail")
    public ResponseEntity<ProcessingCallbackResponse> failProcessing(
            @Valid @RequestBody ProcessingFailureRequest request) {
        return ResponseEntity.ok(mediaProcessingService.failProcessing(request));
    }
}
