package com.mindflow.backend.controller;

import com.mindflow.backend.dto.response.ImageResponse;
import com.mindflow.backend.repository.UserRepository;
import com.mindflow.backend.service.ImageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/images")
@RequiredArgsConstructor
public class ImageController {

    private final ImageService imageService;
    private final UserRepository userRepository;

    private Long getUserId(Authentication auth) {
        return userRepository.findByUsername(auth.getName())
                .orElseThrow(() -> new RuntimeException("User not found")).getId();
    }

    @PostMapping("/upload")
    public ResponseEntity<ImageResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "noteId", required = false) Long noteId,
            Authentication authentication) {
        Long userId = getUserId(authentication);
        return ResponseEntity.ok(imageService.upload(file, noteId, userId));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, Authentication authentication) {
        Long userId = getUserId(authentication);
        imageService.delete(id, userId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<List<ImageResponse>> list(
            @RequestParam(value = "noteId", required = false) Long noteId,
            Authentication authentication) {
        Long userId = getUserId(authentication);
        if (noteId != null) {
            return ResponseEntity.ok(imageService.getByNoteId(noteId, userId));
        }
        return ResponseEntity.ok(imageService.getByUserId(userId));
    }
}
