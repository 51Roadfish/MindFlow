package com.mindflow.backend.repository;

import com.mindflow.backend.domain.Image;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ImageRepository extends JpaRepository<Image, Long> {
    List<Image> findByUserId(Long userId);
    List<Image> findByNoteId(Long noteId);
    List<Image> findByUserIdAndNoteId(Long userId, Long noteId);
    List<Image> findByUserIdAndNoteIdIsNull(Long userId);
}
