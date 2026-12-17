package com.caizhitong.module.file;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.SysFile;
import com.caizhitong.domain.mapper.SysFileMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;

/** 文件上传/下载/删除。对象 key: {bizType}/{yyyy/MM}/{uuid}.{ext}。 */
@Slf4j
@Service
public class FileService {
    public static final long MAX_SIZE = 20L * 1024 * 1024;
    private static final Pattern BIZ_TYPE = Pattern.compile("^[A-Z][A-Z0-9_]{0,31}$");
    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyy/MM");

    private final FileStorage storage;
    private final LocalFileStorage local;
    private final SysFileMapper mapper;

    public FileService(FileStorage storage, LocalFileStorage local, SysFileMapper mapper) {
        this.storage = storage;
        this.local = local;
        this.mapper = mapper;
    }

    public SysFile upload(MultipartFile file, String bizType, Long bizId, Long uploaderId) throws IOException {
        if (file == null || file.isEmpty()) throw BizException.badRequest("请选择文件");
        if (file.getSize() > MAX_SIZE) throw new BizException(ErrorCode.FILE_TOO_LARGE, "文件不能超过 20MB");
        String bt = bizType == null ? "" : bizType.trim().toUpperCase();
        if (!BIZ_TYPE.matcher(bt).matches()) throw BizException.badRequest("bizType 格式错误");
        String original = sanitizeName(file.getOriginalFilename());
        String ext = FileTypeChecker.extension(original);
        byte[] head;
        try (InputStream in = file.getInputStream()) {
            head = in.readNBytes(16);
        }
        String contentType = FileTypeChecker.check(ext, head);
        String key = bt + "/" + LocalDate.now(ZoneId.of("Asia/Shanghai")).format(YM) + "/"
                + UUID.randomUUID().toString().replace("-", "") + "." + ext;
        MessageDigest md = sha256();
        try (InputStream in = new DigestInputStream(file.getInputStream(), md)) {
            storage.put(key, in, file.getSize(), contentType);
        }
        SysFile f = new SysFile();
        f.setBucket(storage.bucket());
        f.setObjectKey(key);
        f.setOriginalName(original);
        f.setContentType(contentType);
        f.setSizeBytes(file.getSize());
        f.setSha256(HexFormat.of().formatHex(md.digest()));
        f.setBizType(bt);
        f.setBizId(bizId);
        f.setUploaderId(uploaderId);
        try {
            mapper.insert(f);
        } catch (RuntimeException e) {
            storage.delete(key);
            throw e;
        }
        return f;
    }

    public SysFile get(Long id) {
        SysFile f = mapper.selectById(id);
        if (f == null) throw BizException.notFound("文件");
        return f;
    }

    public InputStream open(SysFile f) throws IOException {
        return storageOf(f).get(f.getObjectKey());
    }

    public void delete(Long id) {
        SysFile f = get(id);
        mapper.deleteById(id);
        try {
            storageOf(f).delete(f.getObjectKey());
        } catch (IOException e) {
            log.warn("删除存储对象失败(元数据已删除): {}", f.getObjectKey(), e);
        }
    }

    /** 按记录的 bucket 路由: 本地文件始终读本地。 */
    private FileStorage storageOf(SysFile f) {
        return LocalFileStorage.BUCKET.equals(f.getBucket()) ? local : storage;
    }

    public static FileVO toVO(SysFile f) {
        return new FileVO(f.getId(), f.getOriginalName(), f.getContentType(), f.getSizeBytes(), f.getBizType(),
                f.getBizId(), "/api/v1/files/" + f.getId() + "/download", f.getCreatedAt());
    }

    static String sanitizeName(String name) {
        if (name == null || name.isBlank()) return "file";
        String n = name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"]", "_");
        return n.length() > 200 ? n.substring(n.length() - 200) : n;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
