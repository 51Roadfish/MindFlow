import React, { useState, useEffect } from 'react';
import { Input, List, Typography, Image, Empty, Space } from 'antd';
import { FileTextOutlined } from '@ant-design/icons';
import { useSearchParams, useNavigate } from 'react-router-dom';
import request from '../../utils/request';

interface SearchResult {
  noteId: number;
  noteTitle: string;
  snippet: string;
  imageUrls: string[];
}

export default function AISearch() {
  const [searchParams, setSearchParams] = useSearchParams();
  const navigate = useNavigate();
  const q = searchParams.get('q') || '';
  const [results, setResults] = useState<SearchResult[]>([]);
  const [loading, setLoading] = useState(false);
  const [searched, setSearched] = useState(false);

  useEffect(() => {
    if (q) handleSearch(q);
  }, [q]);

  const handleSearch = async (val: string) => {
    if (!val) return;
    setSearchParams({ q: val });
    setLoading(true);
    setSearched(true);
    try {
      const res: any = await request.post('/ai/search', { query: val });
      const data = Array.isArray(res) ? res : [];
      setResults(data);
    } catch (e) {
      setResults([]);
    }
    setLoading(false);
  };

  const highlight = (text: string, keyword: string) => {
    if (!keyword) return text;
    const idx = text.toLowerCase().indexOf(keyword.toLowerCase());
    if (idx < 0) return text;
    const before = text.substring(0, idx);
    const match = text.substring(idx, idx + keyword.length);
    const after = text.substring(idx + keyword.length);
    return <>{before}<mark style={{ background: '#ffd666', padding: 0 }}>{match}</mark>{after}</>;
  };

  return (
    <div>
      <Typography.Title level={3}>AI 语义搜索</Typography.Title>
      <Input.Search
        size="large"
        defaultValue={q}
        onSearch={handleSearch}
        placeholder="输入关键词搜索笔记..."
        loading={loading}
        style={{ marginBottom: 24 }}
      />
      {searched && results.length === 0 && !loading && (
        <Empty description="未找到相关笔记" />
      )}
      <List
        loading={loading}
        dataSource={results}
        renderItem={(item: SearchResult) => (
          <List.Item
            style={{ cursor: 'pointer' }}
            onClick={() => navigate(`/notes/${item.noteId}`)}
          >
            <List.Item.Meta
              avatar={
                item.imageUrls.length > 0 ? (
                  <Image
                    src={item.imageUrls[0]}
                    width={80}
                    height={60}
                    style={{ objectFit: 'cover', borderRadius: 4 }}
                    preview={false}
                  />
                ) : (
                  <div style={{
                    width: 80, height: 60, background: '#f5f5f5', borderRadius: 4,
                    display: 'flex', alignItems: 'center', justifyContent: 'center'
                  }}>
                    <FileTextOutlined style={{ fontSize: 24, color: '#bbb' }} />
                  </div>
                )
              }
              title={
                <Typography.Link onClick={e => { e.stopPropagation(); navigate(`/notes/${item.noteId}`); }}>
                  {item.noteTitle || '无标题文档'}
                </Typography.Link>
              }
              description={
                <div>
                  <Typography.Paragraph
                    type="secondary"
                    ellipsis={{ rows: 2 }}
                    style={{ marginBottom: 4 }}
                  >
                    {highlight(item.snippet, q)}
                  </Typography.Paragraph>
                  {item.imageUrls.length > 1 && (
                    <Space style={{ marginTop: 4 }}>
                      {item.imageUrls.map((url, i) => (
                        <Image
                          key={i}
                          src={url}
                          width={40}
                          height={30}
                          style={{ objectFit: 'cover', borderRadius: 2 }}
                          preview={{ mask: null as any }}
                        />
                      ))}
                    </Space>
                  )}
                </div>
              }
            />
          </List.Item>
        )}
      />
    </div>
  );
}
