package com.github.sparkzxl.oss.executor;

import com.github.sparkzxl.oss.entity.OssMetadata;

import java.io.Closeable;

/**
 * 未知大小的流式分片写入句柄。
 *
 * <p>字节边到达边分片发送，不落本地临时文件；写入线程必须与创建线程一致。
 * 正常结束调用 {@link #finish()}，中断时调用 {@link #close()} 丢弃已发送分片；
 * 失败统一抛出 {@code OssException}。</p>
 *
 * @author zhouxinlei
 * @since 2026-12-01
 */
public interface OssStreamUploader extends Closeable {

    /**
     * 写入一段字节；攒满一片后异步发送，在途分片达到上限时阻塞写入线程形成背压。
     *
     * @param bytes 字节数组
     * @param offset 起始偏移
     * @param length 字节长度
     */
    void write(byte[] bytes, int offset, int length);

    /**
     * 发送末片并完成对象，回读实际对象元信息。
     *
     * @return 完成后回读得到的实际对象元信息
     */
    OssMetadata finish();

    /**
     * 未完成时中止并丢弃已发送分片；已完成时无操作。
     */
    @Override
    void close();
}
