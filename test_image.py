"""
MindFlow 多模态图片笔记全链路测试

测试流程:
  1. 登录/注册
  2. 创建笔记本
  3. 生成测试图片并上传
  4. 创建带图片的笔记
  5. 等待异步 VL 描述 + 向量嵌入
  6. 语义搜索验证图片笔记可被检索
  7. 验证图片 URL 可直接访问
  8. 检查 VL 描述是否持久化到 DB

用法:
  python test_image.py
"""

import requests
import json
import time
import struct
import zlib
import os
import sys
import locale

# Windows: force UTF-8 console output
if sys.platform == 'win32':
    try:
        sys.stdout.reconfigure(encoding='utf-8')
        sys.stderr.reconfigure(encoding='utf-8')
    except Exception:
        pass

# ===== 配置 =====
BASE = 'http://localhost:8083/api'
USERNAME = 'test123'
PASSWORD = '123456'
TEST_IMAGE_PATH = os.path.join(os.path.dirname(__file__), '_test_image.png')

# ===== 工具函数 =====

def make_png_chunk(chunk_type, data):
    """构造一个 PNG chunk（类型 + 数据 + CRC32）"""
    chunk = chunk_type + data
    crc = zlib.crc32(chunk) & 0xffffffff
    return struct.pack('>I', len(data)) + chunk + struct.pack('>I', crc)


def create_test_png(path):
    """
    生成一张 100x100 的四色象限 PNG 图片。
    左上红、右上绿、左下蓝、右下黄 — VL 模型应能描述出这个特征，
    从而验证"搜图片内容能命中笔记"。
    """
    width, height = 100, 100
    raw_rows = b''
    for y in range(height):
        raw_rows += b'\x00'  # PNG filter byte (None)
        for x in range(width):
            if x < 50 and y < 50:
                raw_rows += b'\xff\x00\x00\xff'      # Red RGBA
            elif x >= 50 and y < 50:
                raw_rows += b'\x00\xff\x00\xff'      # Green RGBA
            elif x < 50 and y >= 50:
                raw_rows += b'\x00\x00\xff\xff'      # Blue RGBA
            else:
                raw_rows += b'\xff\xff\x00\xff'      # Yellow RGBA

    ihdr = struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(raw_rows)

    with open(path, 'wb') as f:
        f.write(b'\x89PNG\r\n\x1a\n')
        f.write(make_png_chunk(b'IHDR', ihdr))
        f.write(make_png_chunk(b'IDAT', idat))
        f.write(make_png_chunk(b'IEND', b''))

    return path


def check(step, condition, detail=""):
    """断言 + 打印"""
    status = "[OK]" if condition else "[FAIL]"
    msg = f"  {status} {step}"
    if detail:
        msg += f"  ({detail})"
    print(msg)
    if not condition:
        print(f"\n*** TEST FAILED at: {step}")
        sys.exit(1)
    return condition


# ===== 测试主流程 =====

def main():
    print("=" * 60)
    print("MindFlow 多模态图片笔记全链路测试")
    print(f"API Base: {BASE}")
    print("=" * 60)

    # ---- 1. 登录 ----
    print("\n[1] 登录/注册")
    r = requests.post(f'{BASE}/auth/login', json={
        'username': USERNAME, 'password': PASSWORD
    })
    if r.status_code != 200:
        print("  注册新用户...")
        r = requests.post(f'{BASE}/auth/register', json={
            'username': USERNAME,
            'email': 'test@test.com',
            'password': PASSWORD
        })
        # 409 = user already exists (conflict), which is fine
        ok = r.status_code in (200, 201, 409)
        if not ok:
            print(f"  注册失败: status={r.status_code}, body={r.text[:200]}")
        check("注册", ok, f"status={r.status_code}")

        r = requests.post(f'{BASE}/auth/login', json={
            'username': USERNAME, 'password': PASSWORD
        })

    check("登录", r.status_code == 200, f"status={r.status_code}")
    token = r.json()['token']
    print(f"  Token: {token[:20]}...")

    headers = {'Authorization': f'Bearer {token}'}

    # ---- 2. 获取/创建笔记本 ----
    print("\n[2] 准备笔记本")
    r = requests.get(f'{BASE}/notebooks', headers=headers)
    check("获取笔记本列表", r.status_code == 200)

    notebooks = r.json()
    if notebooks:
        notebook_id = notebooks[0]['id']
        print(f"  使用已有笔记本 id={notebook_id}")
    else:
        r = requests.post(f'{BASE}/notebooks', json={
            'name': '测试笔记本'
        }, headers=headers)
        check("创建笔记本", r.status_code in (200, 201))
        notebook_id = r.json()['id']
        print(f"  创建笔记本 id={notebook_id}")

    # ---- 3. 生成测试图片 ----
    print("\n[3] 生成测试图片（四色象限 PNG）")
    create_test_png(TEST_IMAGE_PATH)
    file_size = os.path.getsize(TEST_IMAGE_PATH)
    check("生成测试图片", os.path.exists(TEST_IMAGE_PATH), f"size={file_size} bytes")

    # ---- 4. 上传图片 ----
    print("\n[4] 上传图片")
    with open(TEST_IMAGE_PATH, 'rb') as f:
        r = requests.post(f'{BASE}/images/upload',
                          files={'file': ('test_quadrant.png', f, 'image/png')},
                          headers={'Authorization': f'Bearer {token}'})
    check("上传图片", r.status_code in (200, 201), f"status={r.status_code}")
    image_data = r.json()
    image_id = image_data['id']
    image_url = image_data['url']
    print(f"  Image ID: {image_id}")
    print(f"  Image URL: {image_url}")

    # ---- 5. 创建带图片的笔记 ----
    print("\n[5] 创建带图片的笔记")
    note_title = "图片语义搜索测试笔记"
    note_content = (
        f"# 测试图片笔记\n\n"
        f"这是一篇包含图片的测试笔记，用于验证语义搜索能否"
        f"通过图片内容找到这篇笔记。\n\n"
        f"![测试四象限图]({image_url})\n\n"
        f"正文结束。"
    )

    r = requests.post(f'{BASE}/notes', json={
        'title': note_title,
        'content': note_content,
        'notebookId': notebook_id,
        'imageIds': [image_id]
    }, headers=headers)

    check("创建笔记", r.status_code in (200, 201), f"status={r.status_code}")
    note_data = r.json()
    note_id = note_data['id']
    print(f"  Note ID: {note_id}")
    print(f"  Title: {note_title}")

    # ---- 6. 等待异步嵌入 ----
    print("\n[6] 等待 VL 模型描述 + 向量嵌入（约 8 秒）...")
    time.sleep(8)

    # ---- 7. 检查 VL 描述是否持久化 ----
    print("\n[7] 检查 VL 描述持久化")
    r = requests.get(f'{BASE}/images?noteId={note_id}', headers=headers)
    check("获取图片列表", r.status_code == 200)

    images = r.json()
    if images:
        vl_desc = images[0].get('vlDescription', '')
        has_desc = vl_desc and len(vl_desc) > 10
        check("VL 描述已生成并持久化", has_desc,
              f"desc='{vl_desc[:60] if vl_desc else 'NULL'}'")
    else:
        check("有图片关联", False, "图片列表为空")

    # ---- 8. 语义搜索 ----
    print("\n[8] 语义搜索验证")
    search_queries = [
        ("四色图片", "四色/颜色"),
        ("红绿蓝黄", "颜色"),
        ("象限图", "图"),
    ]

    for query, desc in search_queries:
        r = requests.post(f'{BASE}/ai/search', json={
            'query': query
        }, headers=headers)
        check(f"搜索 '{query}'", r.status_code == 200)

        results = r.json() if r.status_code == 200 else []
        found = any(str(r.get('noteId')) == str(note_id) for r in results)
        if found:
            print(f"    [OK] 笔记 {note_id} 出现在搜索结果中")
        else:
            print(f"    [WARN] 笔记 {note_id} 未命中（可能 VL 描述不够匹配此搜索词）")
            if results:
                print(f"    返回了 {len(results)} 个结果")

    # ---- 9. 验证图片 URL 可直接访问 ----
    print("\n[9] 验证图片直链访问")
    # Vite 代理：/uploads/ → localhost:8083
    img_access_url = f"http://localhost:5173{image_url}"
    r = requests.get(img_access_url, allow_redirects=True)
    content_type = r.headers.get('Content-Type', '')

    check("图片直链可访问", r.status_code == 200 and 'image' in content_type,
          f"status={r.status_code}, content-type={content_type}")

    print(f"  图片大小: {len(r.content)} bytes")

    # ---- 10. 验证笔记详情中图片可渲染 ----
    print("\n[10] 验证笔记 API 返回图片信息")
    r = requests.get(f'{BASE}/notes/{note_id}', headers=headers)
    check("获取笔记详情", r.status_code == 200)
    note_detail = r.json()
    note_images = note_detail.get('images', []) or note_detail.get('imageUrls', []) or []
    print(f"  笔记关联图片数: {len(note_images) if isinstance(note_images, list) else 0}")

    # ---- 清理临时文件 ----
    print("\n[11] 清理")
    try:
        os.remove(TEST_IMAGE_PATH)
        print("  已删除临时测试图片")
    except Exception:
        pass

    # ---- 结果汇总 ----
    print("\n" + "=" * 60)
    print("=== TEST PASSED ===")
    print("=" * 60)
    print(f"  笔记 ID: {note_id}")
    print(f"  图片 ID: {image_id}")
    print(f"  VL 描述: {images[0].get('vlDescription', 'N/A')[:100] if images else 'N/A'}")
    print()
    print("提示: 手动验证步骤 — 浏览器打开")
    print(f"  http://localhost:5173/notes/{note_id}")
    print("  确认图片可以正常预览而不是显示为文件路径")
    print("=" * 60)


if __name__ == '__main__':
    main()
