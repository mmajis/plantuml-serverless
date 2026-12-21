package com.nitor.plantuml;

import com.amazonaws.services.lambda.runtime.log4j2.LambdaAppender;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configurator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The production logging configuration loads and logs through the Lambda appender. */
class LoggingConfigTest {

    @Test
    void productionConfigUsesLambdaAppender() {
        try (LoggerContext context = Configurator.initialize("production-config-test", "classpath:log4j2.xml")) {
            Appender appender = context.getConfiguration().getAppender("Lambda");
            assertInstanceOf(LambdaAppender.class, appender);
            assertTrue(appender.isStarted());
            assertTrue(context.getRootLogger().getAppenders().containsKey("Lambda"));
        }
    }
}
