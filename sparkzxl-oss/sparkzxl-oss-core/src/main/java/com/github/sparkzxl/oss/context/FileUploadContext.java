package com.github.sparkzxl.oss.context;

import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.core.util.ArgumentAssert;
import com.github.sparkzxl.oss.OssTemplate;
import com.github.sparkzxl.oss.entity.FileUploadInfo;
import com.github.sparkzxl.oss.entity.OssMetadata;
import com.github.sparkzxl.oss.entity.OssPushObjectResponse;
import com.github.sparkzxl.oss.entity.PartData;
import com.github.sparkzxl.oss.entity.UploadUrlsInfo;
import com.github.sparkzxl.oss.executor.OssExecutor;
import com.github.sparkzxl.oss.executor.OssStreamUploader;
import com.github.sparkzxl.oss.generator.ObjectNameGenerator;
import com.github.sparkzxl.oss.operation.OssDefaultClientResolver;
import com.github.sparkzxl.oss.operation.OssOperationContextManager;
import com.github.sparkzxl.oss.operation.OssOperationContextScope;
import com.github.sparkzxl.oss.properties.Configuration;
import com.github.sparkzxl.oss.support.OssErrorCode;
import com.github.sparkzxl.oss.support.OssException;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.net.URL;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 文件上传下载。
 *
 * <p>编排组件内置操作域兜底：当前线程无显式操作域时，按默认客户端自动建立域，
 * 方法结束后关闭；已有域时复用在途句柄，方法结束不改变外层栈。显式域宿主
 * （经 {@code OssTemplate#openOperation} 或自动建域监听器建域）行为不变。</p>
 *
 * @author zhouxinlei
 * @since 2024-11-15 15:34:39
 */
@Slf4j
public class FileUploadContext {

    /**
     * 流式上传默认分片大小（8MiB），在途分片数由执行器约束。
     */
    private static final long STREAM_UPLOAD_PART_SIZE = 8L * 1024 * 1024;

    @Value("${spring.profiles.active}")
    private String environment;

    @Resource
    private OssTemplate ossTemplate;

    private final OssDefaultClientResolver ossDefaultClientResolver;

    /**
     * 构造文件上传编排组件。
     *
     * @param ossDefaultClientResolver 默认客户端标识解析器
     */
    public FileUploadContext(OssDefaultClientResolver ossDefaultClientResolver) {
        this.ossDefaultClientResolver = ossDefaultClientResolver;
    }

    /**
     * 无显式操作域时按默认客户端建立域；已有域时返回 null，方法结束不关闭外层。
     *
     * @return 本次调用拥有的操作域，复用外层时为 null
     */
    private OssOperationContextScope openScopeIfAbsent() {
        if (OssOperationContextManager.hasScope()) {
            return null;
        }
        return ossTemplate.openOperation(ossDefaultClientResolver.requireClientId());
    }

    /**
     * 获取当前执行器；须在显式操作域内调用
     * （{@code @OSSUpload} 自动域或 {@code OssTemplate#openOperation}），
     * 返回的执行器仅在该域存活期内有效。
     *
     * @return 当前显式操作域持有的固定执行器
     */
    public OssExecutor obtainExecutor() {
        return ossTemplate.obtainExecutor();
    }

    /**
     * 读取执行器当前目标的桶名称。
     *
     * @param executor 当前操作域内的执行器
     * @return 桶名称
     */
    private String obtainBucketNameInScope(OssExecutor executor) {
        Configuration configuration = executor.obtainConfigInfo();
        ArgumentAssert.notNull(configuration, "未加载文件存储配置信息，请联系管理员");
        return configuration.getBucketName();
    }

    /**
     * 加载OSS对象名称生成器，为空时返回默认生成器
     *
     * @param objectNameGenerator OSS对象名称生成器
     * @return 本次操作使用的对象键生成器
     */
    private ObjectNameGenerator loadObjectNameGenerator(ObjectNameGenerator objectNameGenerator) {
        if (ObjectUtils.isNotEmpty(objectNameGenerator)) {
            return objectNameGenerator;
        } else {
            return ObjectNameGenerator.DEFAULT_OBJECT_NAME_GENERATOR;
        }
    }

    /**
     * 文件上传
     *
     * @param multipartFile 文件对象
     * @return 包含实际对象位置与元信息的上传响应
     */
    public OssPushObjectResponse uploadFile(MultipartFile multipartFile) {
        return uploadFile(multipartFile, null);
    }

    /**
     * 文件上传
     *
     * @param multipartFile 文件对象
     * @param objectNameGenerator OSS对象名称生成器
     * @return 包含实际对象位置与元信息的上传响应
     */
    public OssPushObjectResponse uploadFile(
            MultipartFile multipartFile, ObjectNameGenerator objectNameGenerator) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            ArgumentAssert.notNull(multipartFile, "上传的文件为空");
            String originalFileName = multipartFile.getOriginalFilename();
            String bucketName = obtainBucketNameInScope(executor);
            String tenantId = RequestLocalContextHolder.getTenantId();
            log.info(
                    "OSS Configuration tenantId: {},clientId: {},bucketName: {}",
                    tenantId,
                    executor.obtainConfigInfo().getClientId(),
                    bucketName);
            String objectName =
                    executor.obtainConfigInfo().getObjectPrefix()
                            + loadObjectNameGenerator(objectNameGenerator)
                            .generator(environment, tenantId, originalFileName);
            OssPushObjectResponse ossPushObjectResponse =
                    executor.putObject(bucketName, objectName, multipartFile);
            ArgumentAssert.notNull(ossPushObjectResponse, "文件上传结果为空");
            return ossPushObjectResponse;
        }
    }

    /**
     * URL文件上传
     *
     * @param originalFileName 文件名
     * @param url 文件地址
     * @return 上传信息及固定目标对象地址
     */
    public OssPushObjectResponse uploadUrlFile(String originalFileName, URL url) {
        return uploadUrlFile(originalFileName, url, null);
    }

    /**
     * URL文件上传
     *
     * @param originalFileName 原始文件名
     * @param url 文件地址
     * @param objectNameGenerator OSS对象名称生成器
     * @return 上传信息及固定目标对象地址
     */
    public OssPushObjectResponse uploadUrlFile(
            String originalFileName, URL url, ObjectNameGenerator objectNameGenerator) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            ArgumentAssert.notEmpty(originalFileName, "文件名不能为空");
            ArgumentAssert.notNull(url, "远程文件地址为空，无法上传");
            String bucketName = obtainBucketNameInScope(executor);
            String objectName =
                    executor.obtainConfigInfo().getObjectPrefix()
                            + loadObjectNameGenerator(objectNameGenerator)
                            .generator(
                                    environment,
                                    RequestLocalContextHolder.getTenantId(),
                                    originalFileName);
            OssPushObjectResponse ossPushObjectResponse =
                    executor.putObject(bucketName, objectName, url);
            ArgumentAssert.notNull(ossPushObjectResponse, "文件上传结果为空");
            return ossPushObjectResponse;
        }
    }

    /**
     * 上传本地文件
     *
     * @param originalFileName 原始文件名
     * @param file 本地文件
     * @return 包含实际对象位置与元信息的上传响应
     */
    public OssPushObjectResponse uploadLocalFile(String originalFileName, File file) {
        return uploadLocalFile(originalFileName, file, null);
    }

    /**
     * 上传本地文件
     *
     * @param originalFileName 原始文件名
     * @param file 本地文件
     * @param objectNameGenerator OSS对象名称生成器
     * @return 包含实际对象位置与元信息的上传响应
     */
    public OssPushObjectResponse uploadLocalFile(
            String originalFileName, File file, ObjectNameGenerator objectNameGenerator) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            ArgumentAssert.notEmpty(originalFileName, "文件名不能为空");
            ArgumentAssert.notNull(file, "文件为空，无法上传");
            String bucketName = obtainBucketNameInScope(executor);
            String objectName =
                    executor.obtainConfigInfo().getObjectPrefix()
                            + loadObjectNameGenerator(objectNameGenerator)
                            .generator(
                                    environment,
                                    RequestLocalContextHolder.getTenantId(),
                                    originalFileName);
            OssPushObjectResponse ossPushObjectResponse =
                    executor.putObject(bucketName, objectName, file, true);
            ArgumentAssert.notNull(ossPushObjectResponse, "文件上传结果为空");
            return ossPushObjectResponse;
        }
    }

    /**
     * 流式上传
     *
     * <p>字节边到达边分片写入对象，不落本地临时文件；对象键按文件名生成，
     * 喂数回调只负责写入，句柄的完成、中止与关闭由本方法管理。</p>
     *
     * @param originalFileName 原始文件名
     * @param contentType 对象媒体类型
     * @param feeder 向流式写入句柄写入字节的回调
     * @return 包含实际对象位置与元信息的上传响应
     */
    public OssPushObjectResponse uploadStream(
            String originalFileName, String contentType, StreamFeeder feeder) {
        return uploadStream(originalFileName, contentType, STREAM_UPLOAD_PART_SIZE, feeder);
    }

    /**
     * 流式上传
     *
     * <p>字节边到达边分片写入对象，不落本地临时文件；喂数回调抛出异常时
     * 已发送分片被中止丢弃。</p>
     *
     * @param originalFileName 原始文件名
     * @param contentType 对象媒体类型
     * @param partSize 分片大小（字节），不小于 5MiB
     * @param feeder 向流式写入句柄写入字节的回调
     * @return 包含实际对象位置与元信息的上传响应
     */
    public OssPushObjectResponse uploadStream(
            String originalFileName, String contentType, long partSize, StreamFeeder feeder) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            ArgumentAssert.notEmpty(originalFileName, "文件名不能为空");
            ArgumentAssert.notNull(feeder, "字节写入回调为空，无法上传");
            String bucketName = obtainBucketNameInScope(executor);
            String objectName =
                    executor.obtainConfigInfo().getObjectPrefix()
                            + loadObjectNameGenerator(null)
                                    .generator(
                                            environment,
                                            RequestLocalContextHolder.getTenantId(),
                                            originalFileName);
            OssMetadata metadata;
            try (OssStreamUploader uploader =
                    executor.openStreamUpload(bucketName, objectName, contentType, partSize)) {
                feeder.write(uploader);
                metadata = uploader.finish();
            } catch (IOException e) {
                throw new OssException(OssErrorCode.PUT_OBJECT_ERROR, e);
            }
            OssPushObjectResponse ossPushObjectResponse = new OssPushObjectResponse();
            ossPushObjectResponse.setBucketName(bucketName);
            ossPushObjectResponse.setObjectName(objectName);
            ossPushObjectResponse.setSize(metadata.getSize());
            ossPushObjectResponse.setContentType(
                    StringUtils.isEmpty(metadata.getContentType())
                            ? contentType
                            : metadata.getContentType());
            ossPushObjectResponse.setEtag(metadata.getEtag());
            ossPushObjectResponse.setUploadTime(LocalDateTime.now());
            ossPushObjectResponse.setFileName(
                    objectName.substring(objectName.lastIndexOf('/') + 1));
            ossPushObjectResponse.setUrl(executor.getObjectUrl(bucketName, objectName));
            return ossPushObjectResponse;
        }
    }

    /**
     * 删除文件
     *
     * @param bucketName 桶名称
     * @param objectName 对象名称
     */
    public void deleteFile(String bucketName, String objectName) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            executor.obtainConfigInfo().getBucketName();
            executor.removeObject(bucketName, objectName);
        }
    }

    /**
     * 获取文件信息
     *
     * @param originalFilename 原始文件名
     * @return 文件上传结果及固定对象位置
     */
    public ObjectResult getObjectResult(String originalFilename) {
        return getObjectResult(originalFilename, null);
    }

    /**
     * 获取文件信息
     *
     * @param originalFilename 原始文件名
     * @param objectNameGenerator OSS对象名称生成器
     * @return 文件上传结果及固定对象位置
     */
    public ObjectResult getObjectResult(
            String originalFilename, ObjectNameGenerator objectNameGenerator) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            String bucketName = obtainBucketNameInScope(executor);
            ObjectNameGenerator actualGenerator = loadObjectNameGenerator(objectNameGenerator);
            String fileName = actualGenerator.fileNameGenerator().generator(originalFilename);
            String objectName =
                    executor.obtainConfigInfo().getObjectPrefix()
                            + actualGenerator.generator(
                            environment,
                            RequestLocalContextHolder.getTenantId(),
                            originalFilename);
            String fileUrl = executor.getObjectUrl(bucketName, objectName);
            return new ObjectResult(bucketName, objectName, fileName, fileUrl);
        }
    }

    /**
     * 获取OSS文件地址
     *
     * @param bucketName 桶名称
     * @param objectName 对象名称
     * @return 按当前目标生成的字符串结果
     */
    public String getObjectUrl(String bucketName, String objectName) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            return executor.getObjectUrl(bucketName, objectName);
        }
    }

    /**
     * 获取预签名上传地址
     *
     * @param objectName 对象名称
     * @param contentType 文件Content-Type
     * @return 供应商上传标识及各分片的限时签名信息
     */
    public UploadUrlsInfo getUploadObjectUrl(String objectName, String contentType) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            String bucketName = obtainBucketNameInScope(executor);
            return executor.getPresignedObjectUploadUrl(bucketName, objectName, contentType);
        }
    }

    /**
     * 初始化分片上传
     *
     * @param fileUploadInfo 文件上传信息
     * @param objectName 对象名称
     * @return UploadUrlsInfo 分片上传地址信息
     */
    public UploadUrlsInfo initMultiPartUpload(FileUploadInfo fileUploadInfo, String objectName) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            String bucketName = obtainBucketNameInScope(executor);
            return executor.initMultiPartUpload(fileUploadInfo, bucketName, objectName);
        }
    }

    /**
     * 合并分片上传
     *
     * @param objectName 对象名称
     * @param uploadId 上传Id
     * @return 是否合并成功
     */
    public boolean mergeMultipartUpload(String objectName, String uploadId) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            String bucketName = obtainBucketNameInScope(executor);
            return executor.mergeMultipartUpload(bucketName, objectName, uploadId);
        }
    }

    /**
     * 获取分片数据
     *
     * @param objectName 对象名称
     * @param uploadId 上传Id
     * @return 包含真实分片编号、大小和 ETag 的清单
     */
    public List<PartData> getListParts(String objectName, String uploadId) {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            String bucketName = obtainBucketNameInScope(executor);
            return executor.getListParts(bucketName, objectName, uploadId);
        }
    }

    /**
     * 文件下载
     *
     * @param request HTTP 下载请求
     * @param response HTTP 下载响应
     * @param bucketName bucket名称
     * @param objectName oss对象名称
     * @param fileName 文件名称
     * @throws Exception 异常
     */
    public void download(
            HttpServletRequest request,
            HttpServletResponse response,
            String bucketName,
            String objectName,
            String fileName)
            throws Exception {
        try (OssOperationContextScope scope = openScopeIfAbsent()) {
            OssExecutor executor = ossTemplate.obtainExecutor();
            executor.downloadMultipartFile(bucketName, objectName, fileName, request, response);
        }
    }

    /**
     * 向流式写入句柄写入字节的回调；只负责写入，不负责结束或关闭句柄。
     *
     * @author zhouxinlei
     * @since 2026-12-01
     */
    @FunctionalInterface
    public interface StreamFeeder {

        /**
         * 把字节写入句柄。
         *
         * @param uploader 当前操作域内的流式写入句柄
         * @throws IOException 读取字节源失败
         */
        void write(OssStreamUploader uploader) throws IOException;
    }

    /**
     * ObjectResult 的 OSS 存储适配实现。
     *
     * @author zhouxinlei
     * @see java.lang.AutoCloseable
     * @since 2026-10-06
     */
    @Getter
    @Setter
    public static class ObjectResult implements Serializable {

        private static final long serialVersionUID = -4643773241040725253L;

        private final String bucketName;

        private final String objectName;

        private final String fileName;

        private final String fileUrl;

        /**
         * 保存对象位置和访问地址，用于本次上传结果。
         *
         * @param bucketName Bucket 名称
         * @param objectName 对象键
         * @param fileName   文件名称
         * @param fileUrl    受控文件访问地址
         */
        public ObjectResult(String bucketName, String objectName, String fileName, String fileUrl) {
            this.bucketName = bucketName;
            this.objectName = objectName;
            this.fileName = fileName;
            this.fileUrl = fileUrl;
        }
    }
}
