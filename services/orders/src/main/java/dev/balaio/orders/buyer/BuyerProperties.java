package dev.balaio.orders.buyer;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param sessionTtl       how long a sign-in lasts
 * @param maxFailedSignIns failures in a row that lock an email
 * @param lockout          how long the lock lasts
 * @param bcryptStrength   BCrypt cost (log2 rounds); tests lower it
 */
@ConfigurationProperties("orders.buyers")
public record BuyerProperties(Duration sessionTtl, int maxFailedSignIns, Duration lockout, int bcryptStrength) {}
