package com.brokerage.support;

import com.brokerage.security.CustomerAccessPolicy;
import com.brokerage.security.ProblemDetailsSecurityHandler;
import com.brokerage.security.SecurityConfig;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Puts the real security rules. Slice tests authenticate
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import({SecurityConfig.class, CustomerAccessPolicy.class, ProblemDetailsSecurityHandler.class, NoUsersConfig.class})
@ActiveProfiles("test")
public @interface WithApiSecurity {
}
