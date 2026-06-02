import React, { useRef, useState } from 'react';
import { Upload, Button, message } from 'antd';
import { PictureOutlined } from '@ant-design/icons';
import type { UploadFile } from 'antd/es/upload/interface';
import { useAuthStore } from '../store';

interface ImageUploadProps {
  noteId?: number;
  onUploaded: (id: number, url: string, filename: string) => void;
  children?: React.ReactNode;
}

export default function ImageUpload({ noteId, onUploaded, children }: ImageUploadProps) {
  const [uploading, setUploading] = useState(false);
  const fileListRef = useRef<UploadFile[]>([]);

  const customRequest = async (options: any) => {
    const { file, onSuccess, onError } = options;
    setUploading(true);
    try {
      const formData = new FormData();
      formData.append('file', file as File);
      if (noteId) {
        formData.append('noteId', String(noteId));
      }

      const token = useAuthStore.getState().token;
      const res = await fetch('/api/images/upload', {
        method: 'POST',
        headers: { Authorization: `Bearer ${token}` },
        body: formData,
      });

      if (!res.ok) {
        const err = await res.json();
        throw new Error(err.error || 'Upload failed');
      }

      const data = await res.json();
      onUploaded(data.id, data.url, data.originalName || file.name);
      onSuccess(data, file);
      message.success('Image uploaded successfully');
    } catch (e: any) {
      onError(e);
      message.error(e.message || 'Upload failed');
    } finally {
      setUploading(false);
    }
  };

  return (
    <Upload
      customRequest={customRequest}
      showUploadList={false}
      fileList={fileListRef.current}
      accept="image/jpeg,image/png,image/gif,image/webp"
    >
      {children || (
        <Button icon={<PictureOutlined />} loading={uploading}>
          Upload Image
        </Button>
      )}
    </Upload>
  );
}
