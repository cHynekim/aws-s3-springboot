package com.example.awss3springboot;

import io.awspring.cloud.s3.ObjectMetadata;
import io.awspring.cloud.s3.S3Operations;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class AppController {

  private final BoardRepository boardRepository;
  private final S3Operations s3Operations;

  @Value("${spring.cloud.aws.s3.bucket}")
  private String bucketName;

  public AppController(BoardRepository boardRepository, S3Operations s3Operations) {
    this.boardRepository = boardRepository;
    this.s3Operations = s3Operations;
  }

  @GetMapping("health")
  public ResponseEntity<String> healthCheck() {
    return ResponseEntity.ok("Success Health Check");
  }

  // R: 목록 (최신순)
  @GetMapping("boards")
  public ResponseEntity<List<Board>> getBoards() {
    return ResponseEntity.ok(boardRepository.findAll(Sort.by(Sort.Direction.DESC, "id")));
  }

  // R: 상세
  @GetMapping("boards/{id}")
  public ResponseEntity<Board> getBoard(@PathVariable Long id) {
    return boardRepository.findById(id)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
  }

  // C: 작성 (이미지는 선택)
  @PostMapping("boards")
  public ResponseEntity<Board> createBoard(
          @RequestPart(value = "image", required = false) MultipartFile imageFile,
          @RequestPart("title") String title,
          @RequestPart("content") String content
  ) {
    String imageUrl = uploadImage(imageFile);
    Board board = boardRepository.save(new Board(title, content, imageUrl));
    return ResponseEntity.ok(board);
  }

  // U: 수정 (이미지를 보내면 교체 + 기존 S3 파일 삭제)
  @PutMapping("boards/{id}")
  @Transactional
  public ResponseEntity<Board> updateBoard(
          @PathVariable Long id,
          @RequestPart(value = "image", required = false) MultipartFile imageFile,
          @RequestPart("title") String title,
          @RequestPart("content") String content
  ) {
    Board board = boardRepository.findById(id).orElse(null);
    if (board == null) return ResponseEntity.notFound().build();

    String newImageUrl = uploadImage(imageFile);
    if (newImageUrl != null) deleteImage(board.getImageUrl());
    board.update(title, content, newImageUrl);   // @Transactional → 자동 저장(dirty checking)
    return ResponseEntity.ok(board);
  }

  // D: 삭제 (S3 이미지도 같이)
  @DeleteMapping("boards/{id}")
  public ResponseEntity<Void> deleteBoard(@PathVariable Long id) {
    Board board = boardRepository.findById(id).orElse(null);
    if (board == null) return ResponseEntity.notFound().build();

    deleteImage(board.getImageUrl());
    boardRepository.delete(board);
    return ResponseEntity.noContent().build();
  }

  // ---- S3 헬퍼 ----
  private String uploadImage(MultipartFile file) {
    if (file == null || file.isEmpty()) return null;

    String original = file.getOriginalFilename();
    String ext = (original != null && original.contains("."))
            ? original.substring(original.lastIndexOf(".")) : "";
    String key = UUID.randomUUID() + ext;

    try (InputStream in = file.getInputStream()) {
      return s3Operations.upload(bucketName, key, in,
                      ObjectMetadata.builder().contentType(file.getContentType()).build())
              .getURL().toString();
    } catch (IOException e) {
      throw new RuntimeException("S3 업로드 실패", e);
    }
  }

  private void deleteImage(String imageUrl) {
    if (imageUrl == null) return;
    String key = imageUrl.substring(imageUrl.lastIndexOf("/") + 1);  // URL 끝 = 파일명 = key
    s3Operations.deleteObject(bucketName, key);
  }
}