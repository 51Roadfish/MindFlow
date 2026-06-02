package com.mindflow.backend.service;

import com.mindflow.backend.domain.Image;
import com.mindflow.backend.domain.Note;
import com.mindflow.backend.repository.ImageRepository;
import com.mindflow.backend.utils.TextSplitter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddingServiceImpl implements EmbeddingService {

    private final VectorStoreService vectorStoreService;
    private final ImageRepository imageRepository;
    private final VisionService visionService;

    private static final Pattern IMAGE_URL_PATTERN = Pattern.compile(
            "!\\[.*?\\]\\(/uploads/images/(.+?)\\)");

    @Async
    @Override
    public void embedAndStore(Note note) {
        // 1. Delete old vectors for this note (prevent accumulation on update)
        try {
            vectorStoreService.deleteByNoteId(note.getId());
        } catch (Exception e) {
            log.warn("Failed to delete old vectors for note id={}: {}", note.getId(), e.getMessage());
        }

        // 2. Fetch images linked to this note
        List<Image> images = imageRepository.findByNoteId(note.getId());

        // 3. Call VL model for images without descriptions
        for (Image image : images) {
            if (image.getVlDescription() == null || image.getVlDescription().isBlank()) {
                try {
                    String desc = visionService.describeImage(image);
                    if (desc != null && !desc.isBlank()) {
                        image.setVlDescription(desc);
                        imageRepository.save(image);  // Bug fix: persist VL description to DB
                        log.info("VL description saved for image id={}", image.getId());
                    } else {
                        log.warn("VL model returned empty description for image id={}, note id={}",
                                image.getId(), note.getId());
                    }
                } catch (Exception e) {
                    log.error("VL model failed for image id={}, note id={}: {}",
                            image.getId(), note.getId(), e.getMessage());
                }
            }
        }

        // 4. Build content_text: Markdown text + image descriptions
        StringBuilder contentText = new StringBuilder(note.getContent());
        if (contentText.length() == 0) {
            contentText.append(note.getTitle());
        }
        for (Image image : images) {
            if (image.getVlDescription() != null && !image.getVlDescription().isBlank()) {
                contentText.append("\n[图片描述: ").append(image.getVlDescription()).append("]");
            }
        }
        note.setContentText(contentText.toString());

        // 5. Split and vectorize content_text
        List<String> chunks = TextSplitter.split(note.getContentText(), 200);
        List<Document> docs = IntStream.range(0, chunks.size())
                .mapToObj(i -> new Document(chunks.get(i), Map.of(
                        "userId", String.valueOf(note.getUserId()),
                        "noteId", String.valueOf(note.getId()),
                        "noteTitle", note.getTitle(),
                        "chunkIndex", i
                )))
                .collect(Collectors.toList());
        vectorStoreService.save(docs);

        log.info("Embedding complete for note id={}, chunks={}, images={}",
                note.getId(), chunks.size(), images.size());
    }

    // Unused: kept for potential future Markdown-image discovery
    private List<String> extractImagePaths(String markdown) {
        Matcher m = IMAGE_URL_PATTERN.matcher(markdown);
        return m.results().map(r -> r.group(1)).collect(Collectors.toList());
    }
}
