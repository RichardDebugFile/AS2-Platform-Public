import { Alert, Button, List, Select, Space, Typography, Upload } from "antd";
import { useCallback, useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { dataService } from "../../service/dataService";
import StatusIndicator from "../../components/StatusIndicator";

type Watcher = { enabled: boolean; partners: string[]; pending: number; lastPoll: string | null };
type Entry = { name: string; bytes: number; modifiedAt: string };
const root = "/as2/filewatcher";
const folders = ["Outgoing", "Archive", "Error", "Incoming", "MDN"];

interface Props {
    partner: string;
    canEdit: boolean;
}

export default function FolderTransmissions({ partner, canEdit }: Readonly<Props>) {
    const { t } = useTranslation("partners", { keyPrefix: "watcher" });
    const [watcher, setWatcher] = useState<Watcher>();
    const [counts, setCounts] = useState<Record<string, number>>({});
    const [folder, setFolder] = useState("Outgoing");
    const [entries, setEntries] = useState<Entry[]>([]);
    const [error, setError] = useState<string>();
    const [uploading, setUploading] = useState(false);
    const encodedPartner = encodeURIComponent(partner);
    const folderUrl = `${root}/folders/${encodedPartner}/${folder}`;

    const reload = useCallback(async (signal?: AbortSignal) => {
        const [state, stats, files] = await Promise.all([
            dataService.get<Watcher>(`${root}/status`),
            dataService.get<Record<string, number>>(`${root}/stats/${encodedPartner}`),
            dataService.get<Entry[]>(folderUrl),
        ]);
        if (signal?.aborted) return;
        if (state.ok && Array.isArray(state.data.partners)) setWatcher(state.data);
        setCounts(stats.ok ? stats.data : {});
        setEntries(files.ok && Array.isArray(files.data) ? files.data : []);
        setError(files.ok ? undefined : files.error.detail ?? files.error.message);
    }, [encodedPartner, folderUrl]);

    useEffect(() => {
        const controller = new AbortController();
        void Promise.resolve().then(() => {
            if (!controller.signal.aborted) return reload(controller.signal);
        });
        return () => controller.abort();
    }, [reload]);

    async function upload(file: File) {
        setUploading(true);
        const result = await dataService.postBytes(`${root}/upload/${encodedPartner}?${new URLSearchParams({ fileName: file.name })}`, file);
        setUploading(false);
        if (result.ok) {
            setFolder("Outgoing");
            await reload();
        } else {
            setError(result.error.detail ?? result.error.message);
        }
    }

    const automatic = watcher?.enabled && watcher.partners.includes(partner);
    return <Space direction="vertical" style={{ width: "100%" }}>
        <Typography.Title level={5} style={{ margin: 0 }}>{t("title")}</Typography.Title>
        <Space wrap>
            <StatusIndicator level={automatic ? "ok" : "neutral"} label={t(automatic ? "enabled" : "disabled")} />
            <Select aria-label={t("folder")} value={folder} onChange={setFolder} style={{ minWidth: 155 }}
                options={folders.map(name => ({
                    value: name, label: counts[name] === undefined ? name : `${name} (${counts[name]})`,
                }))} />
            <Button onClick={() => void reload()}>{t("refresh")}</Button>
            {canEdit && automatic && <Upload showUploadList={false} beforeUpload={file => { void upload(file); return false; }}>
                <Button loading={uploading}>{t("upload")}</Button>
            </Upload>}
        </Space>
        {error && <Alert type="error" showIcon message={error} />}
        <List size="small" dataSource={entries} locale={{ emptyText: t("empty") }} renderItem={entry => {
            const processing = entry.name.startsWith(".processing-");
            const url = dataService.fileUrl(`${folderUrl}/download?${new URLSearchParams({ fileName: entry.name })}`);
            return <List.Item actions={processing ? [] : [<a key="download" href={url} download>{t("download")}</a>]}>
                <Space direction="vertical" size={0}>
                    <Typography.Text>{entry.name}</Typography.Text>
                    {processing && <Typography.Text type="warning">{t("processing")}</Typography.Text>}
                </Space>
            </List.Item>;
        }} />
    </Space>;
}
