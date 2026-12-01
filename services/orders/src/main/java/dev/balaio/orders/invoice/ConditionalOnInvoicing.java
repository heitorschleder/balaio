package dev.balaio.orders.invoice;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;

/** Only when {@code orders.talao.url} is set: with it empty, the orders service issues no invoices at all. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@ConditionalOnExpression("!'${orders.talao.url:}'.isBlank()")
@interface ConditionalOnInvoicing {}
