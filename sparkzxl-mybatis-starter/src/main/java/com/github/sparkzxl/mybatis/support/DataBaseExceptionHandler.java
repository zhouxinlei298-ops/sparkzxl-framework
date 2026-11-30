package com.github.sparkzxl.mybatis.support;

import cn.hutool.core.exceptions.ExceptionUtil;
import com.github.sparkzxl.core.base.result.R;
import com.github.sparkzxl.core.constant.enums.BeanOrderEnum;
import com.github.sparkzxl.core.support.ExceptionCodeResolver;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.exceptions.TooManyResultsException;
import org.springframework.core.Ordered;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import org.apache.commons.lang3.StringUtils;

import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLSyntaxErrorException;

/**
 * description: 数据库全局异常处理
 *
 * @author zhoux
 */
@Slf4j
@RestControllerAdvice
public class DataBaseExceptionHandler implements Ordered {

    @ExceptionHandler(SQLSyntaxErrorException.class)
    public R<?> handleSqlSyntaxErrorException(SQLSyntaxErrorException e) {
        log.error("SQL异常：", e);
        return safeFail(e, "数据库操作失败，请稍后重试");
    }

    @ExceptionHandler(TooManyResultsException.class)
    public R<?> handleTooManyResultsException(TooManyResultsException e) {
        log.error("SQL异常：", e);
        return safeFail(e, "数据库操作失败，请稍后重试");
    }

    @ExceptionHandler(BadSqlGrammarException.class)
    public R<?> handleBadSqlGrammarException(BadSqlGrammarException e) {
        log.error("SQL异常：", e);
        return safeFail(e, "数据库操作失败，请稍后重试");
    }

    @ExceptionHandler(SQLIntegrityConstraintViolationException.class)
    public R<?> handleSqlIntegrityConstraintViolationException(SQLIntegrityConstraintViolationException e) {
        log.error("SQL完整性约束违反异常：", e);
        return safeFail(e, "数据保存失败，请检查填写内容后重试");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public R<?> handlerDuplicateKeyException(DuplicateKeyException e) {
        log.error("数据重复输入: ", e);
        return safeFail(e, "数据重复，请调整后重试");
    }

    @ExceptionHandler(PersistenceException.class)
    public R<?> handlePersistenceException(PersistenceException e) {
        log.error("持久化异常：", e);
        return safeFail(e, "数据库操作失败，请稍后重试");
    }

    @ExceptionHandler(SQLException.class)
    public R<?> handleSqlException(SQLException e) {
        log.error("SQL异常：", e);
        return safeFail(e, "数据库操作失败，请稍后重试");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public R<?> handlerDataIntegrityViolationException(DataIntegrityViolationException e) {
        log.error("数据库操作异常:", e);
        return safeFail(e, "数据保存失败，请检查填写内容后重试");
    }

    /**
     * 数据库类异常统一出口：错误码沿用解析器结果，消息只回安全提示，
     * SQL Cause / 异常原文仅保留在服务端日志，不再透出给客户端。
     *
     * @param e               数据库类异常参数
     * @param fallbackMessage 安全提示文案参数
     * @return 统一失败响应
     * @author zhouxinlei
     * @since 2026-11-22
     */
    private R<?> safeFail(Throwable e, String fallbackMessage) {
        ExceptionCodeResolver.ResolvedError resolved = ExceptionCodeResolver.resolve(e);
        String message = resolved.errorMessage();
        if (StringUtils.isBlank(message)
                || message.contains("###")
                || message.contains("SQLException")
                || message.contains("nested exception")
                || message.contains("jdbc:")) {
            message = fallbackMessage;
        }
        return R.failDetail(resolved.errorCode(), message);
    }

    @Override
    public int getOrder() {
        return BeanOrderEnum.DATABASE_EXCEPTION_HANDLER_ORDER.getOrder();
    }
}
