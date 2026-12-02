package com.example.shop.validation;

import java.util.Locale;

import org.springframework.boot.validation.autoconfigure.ValidationConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import jakarta.validation.MessageInterpolator;

/**
 * Bean Validation's messages in English, whatever the JVM's language. Spring writes them, by default, in the locale of
 * the thread, which is the JVM's outside a web request: {@code must not be blank} on one machine,
 * {@code não deve estar em branco} on another. Here the interpolator of Spring Boot's validator always takes English,
 * so a log, an exception or a test reads the same everywhere.
 */
@Configuration(proxyBeanMethods = false)
class ValidationConfiguration {

	@Bean
	ValidationConfigurationCustomizer messagesInEnglish() {
		return configuration -> {
			MessageInterpolator interpolator = configuration.getDefaultMessageInterpolator();
			configuration.messageInterpolator(new MessageInterpolator() {

				@Override
				public String interpolate(String template, Context context) {
					return interpolator.interpolate(template, context, Locale.ENGLISH);
				}

				@Override
				public String interpolate(String template, Context context, Locale ignored) {
					return interpolator.interpolate(template, context, Locale.ENGLISH);
				}
			});
		};
	}
}
