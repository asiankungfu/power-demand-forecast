package com.asiankungfu.powerforecast.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * このアノテーションを付けたメソッドは、実行するたびに操作ログ（audit_log）へ記録される。
 * 記録の処理を各メソッドに書かずに済むよう、AOP（{@link AuditAspect}）でまとめて行う。
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Audited {

    /** 操作の名前（例: "job.daily"）。 */
    String action();
}
