# Skill: 多模态图片笔记

## 路由判定

### 应该读这个 Skill 的场景
- 修改图片上传/删除/查询逻辑
- 修改 VL（视觉语言）模型调用流程（图片 → 文字描述）
- 修改图片文件存储策略（本地文件系统路径、格式校验）
- 修改图片与笔记的关联关系
- 修改 Embedding 管道中图片描述的拼接方式
- 修改 VisionService 的 Prompt 或模型配置
- 修改前端图片上传组件（ImageUpload）或编辑器集成
- 修改图片静态资源映射或 Nginx 代理配置

### 不应该读这个 Skill 的场景
- 修改笔记 CRUD（应读 Skill: 笔记管理）
- 修改语义搜索或 RAG 问答（应读 Skill: AI 语义搜索与 RAG 问答）
- 修改意图路由（应读 Skill: 意图路由）
- 修改 AI 写作（应读 Skill: AI 写作助手）
- 修改 AI 复习/出题（应读 Skill: AI 复习与出题）

## 业务领域知识

### 背景
MindFlow 原本只支持纯文本 Markdown 笔记。多模态图片笔记功能使笔记可以包含图片——用户上传图片后，VL（视觉语言）模型自动生成图片的文字描述（"图片说了什么"），描述文本与 Markdown 原文合并后一起向量化存入 pgvector。这样用户搜"系统架构图"就能找到包含架构截图的笔记，即使笔记正文里没有"架构"这个词。

### 核心概念
- **VL 模型（Vision-Language Model）**：能同时理解图片和文本的 AI 模型。本项目使用硅基流动的 `Qwen/Qwen3-VL-8B-Instruct`，通过 OpenAI 兼容 API 调用
- **VisionService**：直接通过 RestTemplate 调用 VL API（不经过 Spring AI，因 M4 版本对视觉支持不完善）。`describeImage()` 是**同步**方法，被异步的 `embedAndStore()` 调用
- **Image 实体**：记录上传图片的元数据（文件名、存储路径、MIME 类型、VL 描述）和归属关系（userId、noteId）。VL 描述生成后会**立即持久化到 DB**（`imageRepository.save()`），避免重复调用 VL 模型
- **content_text 字段**：Note 实体中预留的 LONGTEXT 字段，在嵌入时存储"Markdown 原文 + [图片描述: ...]"的拼接文本，用于分片向量化
- **@Async 单级异步**：仅 `EmbeddingServiceImpl.embedAndStore()` 标记为 `@Async`。VL 调用在其内部同步执行（串行调用每张图片），整体不阻塞笔记保存的 HTTP 响应
- **旧向量清理**：每次 `embedAndStore()` 会先删除该笔记的旧向量（`deleteByNoteId`），避免更新笔记时向量堆积
- **静态资源映射**：`/uploads/**` 映射到本地 `uploads/` 目录，图片直接通过 URL 访问，不经过后端控制器。Vite 开发服务器需配置 `/uploads` 代理转发到后端

### 关键业务规则与不变量

每条规则按 `规则 → 实现 → 位置 → 约束` 格式组织。

1. **图片上传走本地文件系统，不在数据库存 BLOB**
   → 文件写入 `uploads/images/<userId>/<year>/<month>/<uuid>.<ext>`，元数据存 MySQL `images` 表
   → 实现: `ImageServiceImpl.upload()` — `Files.createDirectories()` + `file.transferTo()`
   → 位置: `service/ImageServiceImpl.java:44-72`
   → 约束: Docker 部署需挂载 volume `./uploads:/app/uploads`

2. **VL 模型调用走直接 HTTP，不走 Spring AI**
   → 因 Spring AI 1.0.0-M4 对视觉消息（image_url content）支持不完善，改用 RestTemplate 直接调用 OpenAI 兼容 API
   → 实现: `VisionService.describeImage()` — 是**同步方法**，base64 编码图片 → 构造 `data:image/...;base64,...` URL → POST `/v1/chat/completions`
   → 位置: `service/VisionService.java:42-89`
   → 约束: 图片 base64 编码后可能较大（一般 <2MB），注意 API 请求体大小限制；模型为 `Qwen/Qwen3-VL-8B-Instruct`

3. **图片描述同步生成，在异步嵌入流程中执行**
   → `EmbeddingServiceImpl.embedAndStore()` 标记 `@Async` 不阻塞笔记保存的 HTTP 响应。内部对每张图片**串行同步**调用 `visionService.describeImage(image)`，等待 VL 返回后再处理下一张
   → 每张图片的 VL 调用有独立的 try-catch，单张失败不影响其他图片和文本嵌入
   → 位置: `service/EmbeddingServiceImpl.java:45-62`
   → 约束: VL 调用耗时取决于模型响应速度（通常 2-5 秒/张），多图笔记嵌入总耗时 = 图片数 × 单张耗时

4. **VL 描述立即持久化到数据库**
   → `visionService.describeImage()` 返回描述后，立即调 `imageRepository.save(image)` 写入 `images.vl_description` 字段
   → 作用: ① 避免下次重嵌时重复调用 VL 模型（节省 API 费用）；② API 查询图片时能返回描述文本
   → 位置: `service/EmbeddingServiceImpl.java:52`
   → 约束: 若 save 后事务回滚，描述可能丢失，但 `embedAndStore` 无事务注解，每条 save 自动提交

5. **嵌入前先清理旧向量**
   → `embedAndStore()` 第一步先调 `vectorStoreService.deleteByNoteId(note.getId())`，删除该笔记在 pgvector 中的所有旧向量
   → 作用: 避免更新笔记时新旧向量同时存在（搜索出现重复结果、向量膨胀）
   → 位置: `service/EmbeddingServiceImpl.java:35-40`
   → 约束: deleteByNoteId 通过 JDBC 直接 DELETE FROM vector_store WHERE metadata->>'noteId' = ?，与 Spring AI VectorStore 的写入不走同一连接

6. **content_text 向量化拼接规则**
   → content_text = Markdown 原文 + `"\n[图片描述: " + desc + "]"`（每张图片一条）
   → 实现: `EmbeddingServiceImpl.embedAndStore()` 第 65-75 行
   → 位置: `service/EmbeddingServiceImpl.java:65-75`
   → 约束: 若 Markdown 原文为空，回退使用 title 作为基础文本；只有 VL 描述非空的图片才参与拼接

5. **图片静态访问绕过 Spring Security**
   → `/uploads/**` 在 SecurityConfig 中 `.permitAll()`，不要求 JWT 认证
   → 实现: `SecurityConfig.filterChain()` 中 `.requestMatchers("/uploads/**").permitAll()`
   → 位置: `config/SecurityConfig.java`
   → 约束: 确保 `.permitAll("/uploads/**")` 在 `.anyRequest().authenticated()` 之前

6. **图片格式白名单校验**
   → 仅允许 JPEG、PNG、GIF、WebP，最大 10MB
   → 实现: `ImageServiceImpl.upload()` — `ALLOWED_TYPES` Set + `MAX_SIZE` 常量
   → 位置: `service/ImageServiceImpl.java:33-40`
   → 约束: 前端 Upload 组件也设置了 `accept="image/jpeg,image/png,image/gif,image/webp"` 做双重校验

7. **图片删除同时清理磁盘和数据库**
   → `Files.deleteIfExists()` + `imageRepository.delete()`
   → 实现: `ImageServiceImpl.delete()`
   → 位置: `service/ImageServiceImpl.java:76-88`
   → 约束: 删除图片不自动更新笔记向量（和当前删除笔记不清理向量一致，后续统一处理）

8. **Note 与 Image 是一对多关系**
   → `Note.java` 中 `@OneToMany(fetch = LAZY)` + `@JoinColumn(name = "note_id")`
   → 实现: `Note.images` 字段
   → 位置: `domain/Note.java`
   → 约束: `insertable = false, updatable = false` — 通过 Image 侧维护关联，不从 Note 侧更新

### API 端点速查

| Method | Path | Controller | 权限 | 说明 |
|--------|------|-----------|------|------|
| POST | `/api/images/upload` | `ImageController.upload()` | Bearer Token | 上传图片（可选 noteId） |
| DELETE | `/api/images/{id}` | `ImageController.delete()` | Bearer Token | 删除图片（所有者校验） |
| GET | `/api/images` | `ImageController.list()` | Bearer Token | 图片列表（可选 ?noteId=） |
| GET | `/uploads/**` | 静态资源映射 | 无需认证 | 直接访问图片文件 |

## 核心代码流程

### 图片上传 + 笔记保存流程

```
用户写笔记 → 点击"图片"按钮 → 选择文件
  → POST /api/images/upload (MultipartFile + noteId?)
    → ImageController.upload()
      → ImageService.upload()
        → 校验格式（JPEG/PNG/GIF/WebP）+ 大小（≤10MB）
        → UUID 重命名 → 写入 uploads/images/<userId>/<year>/<month>/
        → 插入 images 表（userId, noteId?, filename, storagePath, ...）
      ← 返回 ImageResponse { id, url, filename, ... }
  → 前端自动插入 ![filename](url) 到 Markdown 光标位置

用户点"保存" POST /api/notes
  → NoteController.createNote()
    → NoteServiceImpl.createNote()
      → noteRepository.save(note)          ← 写入 MySQL
      → embeddingService.embedAndStore(note) ← @Async 异步向量化
        → deleteByNoteId(noteId)           ← 删除该笔记旧向量（防止堆积）
        → findImagesByNoteId() 获取图片列表
        → 对无 VL 描述的图片: visionService.describeImage(image)  ← 同步
          → 描述不为空: imageRepository.save(image) ← 持久化到 DB
          → 描述为空/VL失败: 记录日志，跳过该图片
        → 拼接 content_text = Markdown + [图片描述: ...]
        → TextSplitter.split(contentText, 200)
        → pgvector 写入 vector_store
```

### VL 模型调用流程（同步）

```
VisionService.describeImage(image)    ← 同步方法，在 embedAndStore 中串行调用
  → 从磁盘读取图片字节: Files.readAllBytes(image.storagePath)
  → Base64 编码 → data:<mime>;base64,<data>
  → 构造 OpenAI Vision API 请求:
      POST https://api.siliconflow.cn/v1/chat/completions
      Authorization: Bearer <OPENAI_VL_API_KEY>
      Body: {
        model: "Qwen/Qwen3-VL-8B-Instruct",
        messages: [{
          role: "user",
          content: [
            { type: "image_url", image_url: { url: "data:image/png;base64,..." } },
            { type: "text", text: "请详细描述这张图片的内容..." }
          ]
        }],
        max_tokens: 500
      }
  → 解析响应: choices[0].message.content
  → 返回描述字符串（异常时返回 null）
  → 调用方 (embedAndStore) 收到描述后:
      image.setVlDescription(description)       ← 设置到内存
      imageRepository.save(image)                ← 持久化到 DB
```

### 图片静态访问流程

```
浏览器访问 <img src="/uploads/images/1/2026/05/abc.png" />
  → 本地开发: Vite 代理 /uploads → localhost:8083 (vite.config.ts)
  → Docker 部署: Nginx location /uploads/ → proxy_pass backend:8080
    → Spring WebMvc 静态资源处理
      → ResourceHandler "/uploads/**" → "file:./uploads/"
        → 返回磁盘文件内容（直接流式传输，不经过 Controller）
```

关键代码位置：
- ImageController: `controller/ImageController.java`
- ImageServiceImpl: `service/ImageServiceImpl.java`
- VisionService: `service/VisionService.java`
- EmbeddingServiceImpl: `service/EmbeddingServiceImpl.java:32-98`
- WebConfig 静态映射: `config/WebConfig.java:8-14`
- SecurityConfig 放行: `config/SecurityConfig.java`
- Note 图片关联: `domain/Note.java` (images 字段)
- NoteResponse 映射: `service/NoteServiceImpl.java` (mapToResponse)
- 前端 ImageUpload: `components/ImageUpload.tsx`
- 前端 NoteDetail 集成: `pages/Notes/Detail.tsx` (handleImageUploaded + ImageUpload 按钮)
- Vite 代理配置: `frontend/vite.config.ts` (需同时代理 /api 和 /uploads)
- Nginx 代理: `frontend/nginx.conf` (location /uploads/)
- 集成测试脚本: `test_image.py`

## 数据模型

### images 表（MySQL）

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT (PK) | 自增主键 |
| user_id | BIGINT NOT NULL | 所属用户 |
| note_id | BIGINT | 关联笔记（可为 NULL） |
| filename | VARCHAR(255) NOT NULL | UUID 文件名 |
| original_name | VARCHAR(255) | 原始文件名 |
| mime_type | VARCHAR(50) | MIME 类型（image/png 等） |
| file_size | BIGINT | 字节数 |
| vl_description | TEXT | VL 模型生成的图片内容描述 |
| storage_path | VARCHAR(500) NOT NULL | 磁盘完整路径 |
| created_at | DATETIME | 创建时间 |

索引: `(user_id, note_id)`

### 文件系统

```
uploads/images/<userId>/<year>/<month>/<uuid>.<ext>
```

### Note 实体新增字段

| 字段 | 类型 | 说明 |
|------|------|------|
| images | `@OneToMany List<Image>` | 关联的图片列表（LAZY 加载） |

### content_text 字段（已激活）

Note 的 `content_text`（LONGTEXT）字段建表时预留但之前未使用，现在用于存储"Markdown 原文 + 图片描述"的拼接文本。Embedding 管道直接对该字段进行分片向量化。

## 变更指南

### 修改时机
- 修改 VL 模型 Prompt → 修改 `VisionService.PROMPT` 常量
- 切换 VL 模型（如 Qwen-VL 换成 GPT-4o）→ 修改 `application.yml` 中的 `spring.ai.openai.vision.*` 配置
- 修改图片存储路径 → 修改 `ImageServiceImpl.UPLOAD_ROOT` 常量 + `WebConfig` 资源映射
- 修改图片格式限制 → 修改 `ImageServiceImpl.ALLOWED_TYPES` + 前端 `accept` 属性
- 修改图片大小上限 → 修改 `ImageServiceImpl.MAX_SIZE`
- 修改 content_text 拼接格式 → 修改 `EmbeddingServiceImpl.embedAndStore()` 中的拼接逻辑

### 影响检查清单
- [ ] 修改 VL 模型 → 影响 API 请求格式是否兼容（当前为 OpenAI Vision 格式）
- [ ] 修改图片存储路径 → 影响已上传图片的访问 URL（历史图片 404）
- [ ] 修改 content_text 拼接 → 影响语义搜索结果排序和质量
- [ ] 修改 @OneToMany 加载策略 → 影响 NoteResponse 序列化性能和 N+1 查询
- [ ] 修改 Security 放行规则 → 图片访问是否需要重新认证
- [ ] 修改 Nginx/Vite 代理 → 本地和 Docker 模式下图片访问是否可达
- [ ] 修改 VL 模型名称 → 确认硅基流动 API 上该模型可用（模型可能被下架）

### 常见变更模式

**切换 VL 模型**：
1. 修改 `application.yml` 中 `spring.ai.openai.vision.options.model`
2. 修改 `docker-compose.yml` 中 `SPRING_AI_OPENAI_VISION_OPTIONS_MODEL`
3. 确认新模型支持 OpenAI Vision API 格式
4. 重启服务

**修改 VL Prompt（调整描述风格）**：
```java
// VisionService.java
private static final String PROMPT = "新 prompt 内容...";
```

**增加图片格式支持（如 SVG、TIFF）**：
```java
// ImageServiceImpl.java
private static final Set<String> ALLOWED_TYPES = Set.of(
    "image/jpeg", "image/png", "image/gif", "image/webp", "image/svg+xml"
);
```

**修改 content_text 拼接格式**：
```java
// EmbeddingServiceImpl.embedAndStore()
// 将 "[图片描述: ...]" 改为其他格式
contentText.append("\n[Image alt text: ").append(desc).append("]");
```
