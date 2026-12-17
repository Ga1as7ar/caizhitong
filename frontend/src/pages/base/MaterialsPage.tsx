import { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer, ProTable, type ActionType, type ProColumns } from '@ant-design/pro-components';
import { App, Button, Card, Col, Dropdown, Grid, Input, Popconfirm, Row, Space, Tag, Tree, Typography } from 'antd';
import type { TreeDataNode } from 'antd';
import { DownloadOutlined, MoreOutlined, PlusOutlined, QrcodeOutlined, UploadOutlined } from '@ant-design/icons';
import { api, authUrl, download } from '@/api/request';
import type { CategoryNode, ImportResult, ItemVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import { loadCategoryTree } from '@/components/shared/CategoryTreeSelect';
import QrImageModal from '@/components/stock/QrImageModal';
import StockTag from '@/components/stock/StockTag';
import ExcelImportModal from '@/components/stock/ExcelImportModal';
import ImportResultView from '@/components/stock/ImportResultView';
import { hasRole, useUser } from '@/stores/auth';
import { toProTableRequest } from '@/utils/proTable';
import { friendlyMessage } from '@/utils/bizError';
import { fmtMoney, fmtQty } from '@/utils/format';
import ItemFormModal from './ItemFormModal';

const toTree = (nodes: CategoryNode[]): TreeDataNode[] =>
  nodes.map((n) => ({
    key: n.id,
    title: (
      <span>
        {n.name} <Typography.Text type="secondary" style={{ fontSize: 12 }}>{n.itemCount}</Typography.Text>
      </span>
    ),
    children: n.children?.length ? toTree(n.children) : undefined,
  }));

/** 材料目录: 左侧类目树 + 右侧材料表 */
export default function MaterialsPage() {
  const navigate = useNavigate();
  const user = useUser();
  const { message } = App.useApp();
  const canEdit = hasRole(user, 'LAB_ADMIN');
  const screens = Grid.useBreakpoint();
  const ref = useRef<ActionType>(null);
  const [tree, setTree] = useState<CategoryNode[]>([]);
  const [categoryId, setCategoryId] = useState<number>();
  const [treeKw, setTreeKw] = useState('');
  const [qr, setQr] = useState<ItemVO>();
  const [editing, setEditing] = useState<ItemVO>();
  const [formOpen, setFormOpen] = useState(false);
  const [importOpen, setImportOpen] = useState(false);

  useEffect(() => {
    loadCategoryTree().then(setTree).catch(() => undefined);
  }, []);

  const treeData = useMemo(() => {
    if (!treeKw) return toTree(tree);
    const filter = (nodes: CategoryNode[]): CategoryNode[] =>
      nodes
        .map((n) => ({ ...n, children: filter(n.children ?? []) }))
        .filter((n) => n.name.includes(treeKw) || n.children.length > 0);
    return toTree(filter(tree));
  }, [tree, treeKw]);

  const remove = async (r: ItemVO) => {
    try {
      await api.del(`/items/${r.id}`, { silent: true });
      message.success('已删除');
      ref.current?.reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    }
  };

  const columns: ProColumns<ItemVO>[] = [
    { title: '关键字', dataIndex: 'keyword', hideInTable: true, fieldProps: { placeholder: '名称/编码/品牌/型号' } },
    { title: '编码', dataIndex: 'code', search: false, width: 100, copyable: true },
    {
      title: '名称',
      dataIndex: 'name',
      search: false,
      render: (_, r) => (
        <Space size={4}>
          <a onClick={() => navigate(`/materials/${r.id}`)}>{r.name}</a>
          {r.hazardous && <Tag color="volcano">危化</Tag>}
          {!r.enabled && <Tag>停用</Tag>}
        </Space>
      ),
    },
    { title: '品牌/型号/规格', search: false, ellipsis: true, render: (_, r) => [r.brand, r.model, r.spec].filter(Boolean).join(' / ') || '-' },
    { title: '类目', dataIndex: 'categoryPath', search: false, ellipsis: true, responsive: ['lg'] },
    { title: '库存', dataIndex: 'totalStock', search: false, align: 'right', render: (_, r) => <StockTag item={r} /> },
    { title: '安全库存', dataIndex: 'safeStock', search: false, align: 'right', render: (_, r) => fmtQty(r.safeStock), responsive: ['lg'] },
    { title: '单价', dataIndex: 'unitPrice', search: false, align: 'right', render: (_, r) => fmtMoney(r.unitPrice) },
    { title: '货位', dataIndex: 'location', search: false, responsive: ['xl'] },
    { title: '仅低库存', dataIndex: 'lowStock', valueType: 'switch', hideInTable: true },
    ...(canEdit ? [{ title: '状态', dataIndex: 'enabled', hideInTable: true, valueType: 'select' as const, valueEnum: { true: { text: '启用' }, false: { text: '停用' } } }] : []),
    {
      title: '操作',
      valueType: 'option',
      width: canEdit ? 150 : 80,
      render: (_, r) => [
        <a key="qr" onClick={() => setQr(r)}><QrcodeOutlined /> 二维码</a>,
        ...(canEdit
          ? [
              <a key="edit" onClick={() => { setEditing(r); setFormOpen(true); }}>编辑</a>,
              <Popconfirm key="del" title={`删除 ${r.name}?`} description="有库存或业务记录的材料不能删除" onConfirm={() => remove(r)}>
                <a style={{ color: '#ff4d4f' }}>删除</a>
              </Popconfirm>,
            ]
          : []),
      ],
    },
  ];

  return (
    <PageContainer title="材料目录">
      <NoviceTip steps={['左侧点选类目缩小范围', '输入关键字或勾选“仅低库存”查询', '点击名称查看批次与流水, 点击“二维码”打印材料码']} />
      <Row gutter={16}>
        <Col xs={24} md={6}>
          <Card size="small" title="类目" style={{ marginBottom: 16 }} styles={{ body: { maxHeight: screens.md ? 'calc(100vh - 260px)' : 240, overflow: 'auto' } }}>
            <Input.Search size="small" allowClear placeholder="筛选类目" onChange={(e) => setTreeKw(e.target.value)} style={{ marginBottom: 8 }} />
            <Button type={categoryId ? 'text' : 'link'} size="small" onClick={() => setCategoryId(undefined)}>全部材料</Button>
            <Tree
              blockNode
              defaultExpandAll={false}
              treeData={treeData}
              selectedKeys={categoryId ? [categoryId] : []}
              onSelect={(keys) => setCategoryId(keys[0] as number | undefined)}
            />
          </Card>
        </Col>
        <Col xs={24} md={18}>
          <ProTable<ItemVO>
            rowKey="id"
            actionRef={ref}
            columns={columns}
            params={{ categoryId }}
            request={toProTableRequest<ItemVO>('/items', { transform: (q) => ({ ...q, lowStock: q.lowStock || undefined }) })}
            search={{ labelWidth: 'auto' }}
            pagination={{ defaultPageSize: 20, showSizeChanger: true }}
            scroll={{ x: 900 }}
            toolBarRender={() =>
              canEdit
                ? [
                    <Button key="add" type="primary" icon={<PlusOutlined />} onClick={() => { setEditing(undefined); setFormOpen(true); }}>新增材料</Button>,
                    <Dropdown
                      key="more"
                      menu={{
                        items: [
                          { key: 'import', icon: <UploadOutlined />, label: 'Excel 导入', onClick: () => setImportOpen(true) },
                          {
                            key: 'tpl',
                            icon: <DownloadOutlined />,
                            label: '下载导入模板',
                            onClick: () => download('/items/import-template', undefined, '材料导入模板.xlsx').catch(() => undefined),
                          },
                        ],
                      }}
                    >
                      <Button icon={<MoreOutlined />}>导入</Button>
                    </Dropdown>,
                  ]
                : []
            }
          />
        </Col>
      </Row>
      <QrImageModal
        open={!!qr}
        onClose={() => setQr(undefined)}
        title={qr?.name ?? ''}
        src={qr ? authUrl(`/items/${qr.id}/qrcode`, { size: 300 }) : undefined}
        lines={qr ? [`编码 ${qr.code}`, [qr.brand, qr.spec].filter(Boolean).join(' ')].filter(Boolean) : []}
      />
      <ItemFormModal
        open={formOpen}
        onOpenChange={setFormOpen}
        item={editing}
        defaultCategoryId={categoryId}
        onSaved={() => ref.current?.reload()}
      />
      <ExcelImportModal<ImportResult>
        open={importOpen}
        onClose={() => setImportOpen(false)}
        title="Excel 导入材料"
        uploadUrl="/items/import"
        templateUrl="/items/import-template"
        templateName="材料导入模板.xlsx"
        renderResult={(r) => <ImportResultView result={r} />}
        onSuccess={(r) => r.success > 0 && ref.current?.reload()}
      />
    </PageContainer>
  );
}
