package com.github.sparkzxl.oss.client;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import io.minio.*;
import io.minio.messages.Part;

import java.io.InputStream;
import java.util.concurrent.CompletableFuture;

/**
 * description: Custom Minio Client
 *
 * @author zhouxinlei
 * @since 2025-03-08 20:28:38
 */
public class CustomMinioClient extends MinioAsyncClient {

    /**
     * 继承父类
     *
     * @param client 客户端
     */
    public CustomMinioClient(MinioAsyncClient client) {
        super(client);
    }


    /**
     * 初始化分片上传、获取 uploadId
     *
     * @param bucket           String  存储桶名称
     * @param region           String
     * @param object           String   文件名称
     * @param headers          Multimap<String, String> 请求头
     * @param extraQueryParams Multimap<String, String>
     * @return String
     */
    public String initMultiPartUpload(String bucket, String region, String object, Multimap<String, String> headers, Multimap<String, String> extraQueryParams) throws Exception {
        CreateMultipartUploadResponse response = super.createMultipartUploadAsync(bucket, region, object, headers, extraQueryParams).get();
        return response.result().uploadId();
    }

    /**
     * 合并分片
     *
     * @param bucketName       桶名称
     * @param region           区域
     * @param objectName       oss对象名称
     * @param uploadId         上传的 uploadId
     * @param parts            分片集合
     * @param extraHeaders     Multimap<String, String>
     * @param extraQueryParams Multimap<String, String>
     * @return ObjectWriteResponse
     */
    public ObjectWriteResponse mergeMultipartUpload(String bucketName, String region, String objectName, String uploadId, Part[] parts, Multimap<String, String> extraHeaders, Multimap<String, String> extraQueryParams) throws Exception {
        return super.completeMultipartUploadAsync(bucketName, region, objectName, uploadId, parts, extraHeaders, extraQueryParams).get();
    }

    /**
     * 查询当前上传后的分片信息
     *
     * @param bucketName       桶名称
     * @param region           区域
     * @param objectName       oss对象名称
     * @param maxParts         分片数量
     * @param partNumberMarker 分片起始值
     * @param uploadId         上传的 uploadId
     * @param extraHeaders     Multimap<String, String>
     * @param extraQueryParams Multimap<String, String>
     * @return ListPartsResponse
     */
    public ListPartsResponse listMultipart(String bucketName, String region, String objectName, Integer maxParts, Integer partNumberMarker, String uploadId, Multimap<String, String> extraHeaders, Multimap<String, String> extraQueryParams) throws Exception {
        return super.listPartsAsync(bucketName, region, objectName, maxParts, partNumberMarker, uploadId, extraHeaders, extraQueryParams).get();
    }

    /**
     * 异步写入完整对象（单次 PUT）。
     *
     * <p>字节数组由供应商客户端异步发送，请求完成前不得被修改。</p>
     *
     * @param bucketName  桶名称
     * @param objectName  oss对象名称
     * @param data        完整对象字节
     * @param contentType 对象媒体类型
     * @return ObjectWriteResponse
     */
    public CompletableFuture<ObjectWriteResponse> uploadWholeObjectAsync(String bucketName, String objectName, byte[] data, String contentType) throws Exception {
        Multimap<String, String> headers = HashMultimap.create();
        headers.put("Content-Type", contentType);
        return super.putObjectAsync(bucketName, null, objectName, data, data.length, headers, null);
    }

    /**
     * 异步上传单个分片。
     *
     * <p>字节数组由供应商客户端异步发送，请求完成前不得被修改。</p>
     *
     * @param bucketName 桶名称
     * @param objectName oss对象名称
     * @param data       完整分片字节
     * @param uploadId   供应商分片上传标识
     * @param partNumber 分片编号，从 1 开始
     * @return UploadPartResponse
     */
    public CompletableFuture<UploadPartResponse> uploadPartBytesAsync(String bucketName, String objectName, byte[] data, String uploadId, int partNumber) throws Exception {
        return super.uploadPartAsync(bucketName, null, objectName, data, data.length, uploadId, partNumber, null, null);
    }

    /**
     * 异步流式上传单个分片（服务端中转接片）。
     *
     * <p>供应商客户端在发送前读取流；服务端中转场景单片大小即供应商客户端的
     * 读取窗口，数据由服务端内网上行。</p>
     *
     * @param bucketName 桶名称
     * @param objectName oss对象名称
     * @param data       分片字节流，由调用方关闭
     * @param size       分片字节数，必须与实际读取一致
     * @param uploadId   供应商分片上传标识
     * @param partNumber 分片编号，从 1 开始
     * @return UploadPartResponse
     * @author zhouxinlei
     * @since 2026-12-12
     */
    public CompletableFuture<UploadPartResponse> uploadPartStreamAsync(String bucketName, String objectName, InputStream data, long size, String uploadId, int partNumber) throws Exception {
        return super.uploadPartAsync(bucketName, null, objectName, data, size, uploadId, partNumber, null, null);
    }

    /**
     * Do <a
     * href="https://docs.aws.amazon.com/AmazonS3/latest/API/API_AbortMultipartUpload.html">AbortMultipartUpload
     * S3 API</a>.
     *
     * @param bucketName       Name of the bucket.
     * @param region           Region of the bucket.
     * @param objectName       Object name in the bucket.
     * @param uploadId         Upload ID.
     * @param extraHeaders     Extra headers (Optional).
     * @param extraQueryParams Extra query parameters (Optional).
     * @return AbortMultipartUploadResponse
     */
    @Override
    public AbortMultipartUploadResponse abortMultipartUpload(
            String bucketName,
            String region,
            String objectName,
            String uploadId,
            Multimap<String, String> extraHeaders,
            Multimap<String, String> extraQueryParams) {
        try {
            return abortMultipartUploadAsync(
                    bucketName, region, objectName, uploadId, extraHeaders, extraQueryParams)
                    .get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

}
