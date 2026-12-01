package com.github.sparkzxl.oss.executor;

import com.github.sparkzxl.oss.client.CustomMinioClient;
import com.github.sparkzxl.oss.entity.OssMetadata;
import com.github.sparkzxl.oss.entity.PartData;
import com.github.sparkzxl.oss.operation.MultipartPartsValidator;
import com.github.sparkzxl.oss.support.OssErrorCode;
import com.github.sparkzxl.oss.support.OssException;
import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import io.minio.UploadPartResponse;
import io.minio.messages.Part;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * MinIO 未知大小的流式分片写入；总量不超过一片时退化为单次 PUT。
 *
 * <p>由单一线程写入：攒满一片即异步发送，在途分片达到上限时等待最早的一片，
 * 形成对字节源的背压。分片由供应商客户端的线程发送，不占用公共线程池。</p>
 *
 * @author zhouxinlei
 * @since 2026-12-01
 */
@Slf4j
final class MinioStreamUploader implements OssStreamUploader {

    /**
     * 供应商允许的最大分片数。
     */
    private static final int MAX_PART_COUNT = 10000;

    private final MinioExecutor executor;

    private final CustomMinioClient client;

    private final String bucketName;

    private final String objectName;

    private final String contentType;

    private final long partSize;

    private final int maxInFlight;

    /**
     * 按发送顺序排列的在途分片。
     */
    private final Deque<PartTask> inFlight = new ArrayDeque<>();

    /**
     * 已确认完成的分片清单。
     */
    private final List<PartData> completed = new ArrayList<>();

    /**
     * 正在填充的分片缓冲。
     */
    private byte[] buffer;

    private int buffered;

    private long totalBytes;

    /**
     * 供应商分片上传标识；为空表示尚未进入分片模式。
     */
    private String uploadId;

    private boolean finished;

    private boolean released;

    /**
     * 绑定执行器与固定目标；分片大小已在执行器内校验。
     *
     * @param executor 用于完成后回读元信息的执行器
     * @param client 当前代际持有的原生客户端
     * @param bucketName Bucket 名称
     * @param objectName 对象键
     * @param contentType 对象媒体类型
     * @param partSize 分片大小（字节）
     * @param maxInFlight 在途分片上限
     */
    MinioStreamUploader(
            MinioExecutor executor,
            CustomMinioClient client,
            String bucketName,
            String objectName,
            String contentType,
            long partSize,
            int maxInFlight) {
        this.executor = executor;
        this.client = client;
        this.bucketName = bucketName;
        this.objectName = objectName;
        this.contentType = contentType;
        this.partSize = partSize;
        this.maxInFlight = maxInFlight;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void write(byte[] bytes, int offset, int length) {
        ensureUsable();
        while (length > 0) {
            if (buffered == partSize) {
                // 缓冲已满且后续仍有字节：说明对象超过一片，进入分片模式。
                flushFullPart();
                continue;
            }
            if (buffer == null) {
                buffer = new byte[(int) partSize];
            }
            int chunk = (int) Math.min(length, partSize - buffered);
            System.arraycopy(bytes, offset, buffer, buffered, chunk);
            buffered += chunk;
            offset += chunk;
            length -= chunk;
            totalBytes += chunk;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public OssMetadata finish() {
        ensureUsable();
        if (uploadId == null) {
            putWholeObject();
        } else {
            completeMultipart();
        }
        finished = true;
        OssMetadata metadata = executor.getOssMetadata(bucketName, objectName);
        if (metadata.getSize() != totalBytes) {
            throw new OssException(OssErrorCode.OSS_ERROR.getErrorCode(), "OSS actual object size mismatch");
        }
        return metadata;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void close() {
        if (finished || released) {
            return;
        }
        released = true;
        abortQuietly();
    }

    private void flushFullPart() {
        ensureMultipart();
        submit(buffer, (int) partSize);
        buffer = null;
        buffered = 0;
    }

    private void putWholeObject() {
        byte[] whole = buffer == null ? new byte[0] : Arrays.copyOf(buffer, buffered);
        buffer = null;
        buffered = 0;
        try {
            client.uploadWholeObjectAsync(bucketName, objectName, whole, contentType).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw fail(OssErrorCode.PUT_OBJECT_ERROR, "上传OSS文件失败", e);
        } catch (ExecutionException e) {
            throw fail(OssErrorCode.PUT_OBJECT_ERROR, "上传OSS文件失败", e.getCause());
        } catch (Exception e) {
            throw fail(OssErrorCode.PUT_OBJECT_ERROR, "上传OSS文件失败", e);
        }
    }

    private void completeMultipart() {
        if (buffered > 0) {
            // 末片：恰好满片时直接移交缓冲，否则复制有效长度。
            submit(buffered == partSize ? buffer : Arrays.copyOf(buffer, buffered), buffered);
            buffer = null;
            buffered = 0;
        }
        while (!inFlight.isEmpty()) {
            awaitOldest();
        }
        MultipartPartsValidator.validate(completed, totalBytes, partSize, completed.size());
        Part[] parts = new Part[completed.size()];
        for (int i = 0; i < parts.length; i++) {
            parts[i] = new Part(completed.get(i).getPartNumber(), completed.get(i).getEtag());
        }
        try {
            client.mergeMultipartUpload(bucketName, null, objectName, uploadId, parts, null, null);
        } catch (Exception e) {
            throw fail(OssErrorCode.MULTIPART_UPLOAD_ERROR, "合并分片失败", e);
        }
    }

    private void ensureMultipart() {
        if (uploadId != null) {
            return;
        }
        Multimap<String, String> headers = HashMultimap.create();
        headers.put("Content-Type", contentType);
        try {
            uploadId = client.initMultiPartUpload(bucketName, null, objectName, headers, null);
        } catch (Exception e) {
            throw fail(OssErrorCode.MULTIPART_UPLOAD_ERROR, "初始化分片上传失败", e);
        }
    }

    private void submit(byte[] data, int length) {
        if (completed.size() + inFlight.size() >= MAX_PART_COUNT) {
            throw fail(OssErrorCode.MULTIPART_UPLOAD_ERROR, "分片数量超过供应商上限", null);
        }
        if (inFlight.size() >= maxInFlight) {
            awaitOldest();
        }
        int partNumber = completed.size() + inFlight.size() + 1;
        CompletableFuture<UploadPartResponse> future;
        try {
            future = client.uploadPartBytesAsync(bucketName, objectName, data, uploadId, partNumber);
        } catch (Exception e) {
            throw fail(OssErrorCode.MULTIPART_UPLOAD_ERROR, "发送分片失败", e);
        }
        inFlight.addLast(new PartTask(partNumber, length, future));
    }

    private void awaitOldest() {
        PartTask task = inFlight.pollFirst();
        try {
            UploadPartResponse response = task.future.get();
            PartData part = new PartData();
            part.setPartNumber(task.partNumber);
            part.setSize((long) task.length);
            part.setEtag(response.etag());
            completed.add(part);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw fail(OssErrorCode.MULTIPART_UPLOAD_ERROR, "分片上传被中断", e);
        } catch (ExecutionException e) {
            throw fail(OssErrorCode.MULTIPART_UPLOAD_ERROR, "分片上传失败", e.getCause());
        }
    }

    private void ensureUsable() {
        if (finished || released) {
            throw new IllegalStateException(
                    finished ? "Stream uploader is already finished" : "Stream uploader is already released");
        }
    }

    private OssException fail(OssErrorCode code, String message, Throwable cause) {
        released = true;
        abortQuietly();
        return cause == null
                ? new OssException(code.getErrorCode(), message)
                : new OssException(code.getErrorCode(), message, cause);
    }

    /**
     * 中止未完成的分片上传；先静默等待在途分片结束，避免中止后仍有分片落地。
     */
    private void abortQuietly() {
        if (uploadId == null || finished) {
            return;
        }
        while (!inFlight.isEmpty()) {
            try {
                inFlight.pollFirst().future.join();
            } catch (RuntimeException ignored) {
                // 在途分片的失败不是本次中止的原因，忽略。
            }
        }
        try {
            client.abortMultipartUpload(bucketName, null, objectName, uploadId, null, null);
        } catch (Exception e) {
            log.warn("流式上传中止未确认，{}/{}，uploadId {}：{}", bucketName, objectName, uploadId, e.getMessage());
        }
    }

    /**
     * 已提交、尚未确认的分片。
     *
     * @author zhouxinlei
     * @since 2026-12-01
     */
    private static final class PartTask {

        private final int partNumber;

        private final int length;

        private final CompletableFuture<UploadPartResponse> future;

        PartTask(int partNumber, int length, CompletableFuture<UploadPartResponse> future) {
            this.partNumber = partNumber;
            this.length = length;
            this.future = future;
        }
    }
}
