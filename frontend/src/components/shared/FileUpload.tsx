import { useState } from 'react';
import { Button, Upload } from 'antd';
import type { UploadFile } from 'antd';
import { UploadOutlined, CameraOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { FileVO } from '@/api/types';

interface Props {
  bizType: 'ITEM_MANUAL' | 'ITEM_IMAGE' | 'CONTRACT' | 'RETURN_PHOTO' | 'SCRAP_PHOTO' | 'REPORT';
  value?: number[];
  onChange?: (ids: number[]) => void;
  max?: number;
  /** 图片模式: 移动端直接调起相机拍照 */
  photo?: boolean;
  accept?: string;
}

/** 上传到 /files, 表单值为 fileId 数组 */
export default function FileUpload({ bizType, value = [], onChange, max = 5, photo, accept }: Props) {
  const [files, setFiles] = useState<UploadFile[]>([]);
  return (
    <Upload
      listType={photo ? 'picture-card' : 'text'}
      accept={accept ?? (photo ? 'image/*' : '.pdf,.doc,.docx,.xls,.xlsx,.jpg,.jpeg,.png,.webp')}
      capture={photo ? 'environment' : undefined}
      fileList={files}
      maxCount={max}
      customRequest={async ({ file, onSuccess, onError }) => {
        const fd = new FormData();
        fd.append('file', file as Blob);
        fd.append('bizType', bizType);
        try {
          const vo = await api.upload<FileVO>('/files', fd);
          onSuccess?.(vo);
        } catch (e) {
          onError?.(e as Error);
        }
      }}
      onChange={({ fileList }) => {
        setFiles(fileList);
        const ids = fileList.filter((f) => f.status === 'done').map((f) => (f.response as FileVO).id);
        if (ids.join() !== value.join()) onChange?.(ids);
      }}
    >
      {files.length >= max ? null : photo ? (
        <div><CameraOutlined /><div style={{ marginTop: 4, fontSize: 12 }}>拍照</div></div>
      ) : (
        <Button icon={<UploadOutlined />}>上传文件</Button>
      )}
    </Upload>
  );
}
