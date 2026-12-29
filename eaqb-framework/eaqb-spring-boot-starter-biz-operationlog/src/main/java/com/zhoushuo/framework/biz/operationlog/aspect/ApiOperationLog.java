package com.zhoushuo.framework.biz.operationlog.aspect;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD})
@Documented
public @interface ApiOperationLog {
    /**
     * API 功能描述
     *
     * @return
     */
    String description() default "";

    /** 是否记录请求内容；大批量请求可只记录业务摘要。 */
    boolean recordRequest() default true;

    /** 是否记录响应内容；包含令牌等敏感数据的接口应关闭。 */
    boolean recordResponse() default true;

}
