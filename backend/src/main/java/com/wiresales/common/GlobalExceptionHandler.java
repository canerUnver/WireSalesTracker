package com.wiresales.common;

import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ErrorResponse> handleApi(ApiException e) {
		return ResponseEntity.status(e.status()).body(ErrorResponse.of(e));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException e) {
		Map<String, Object> fields = new LinkedHashMap<>();
		e.getBindingResult().getFieldErrors()
				.forEach(fe -> fields.putIfAbsent(fe.getField(), String.valueOf(fe.getDefaultMessage())));
		return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Girilen bilgilerde hata var. Lütfen alanları kontrol edin.", Map.of("fields", fields));
	}

	@ExceptionHandler({ HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
			MethodArgumentTypeMismatchException.class })
	ResponseEntity<ErrorResponse> handleBadRequest(Exception e) {
		return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "İstek hatalı veya geçersiz bir değer içeriyor.", Map.of());
	}

	@ExceptionHandler(NoResourceFoundException.class)
	ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException e) {
		return error(HttpStatus.NOT_FOUND, "NOT_FOUND", "Kayıt bulunamadı.", Map.of());
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	ResponseEntity<ErrorResponse> handleMethod(HttpRequestMethodNotSupportedException e) {
		return error(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Bu yöntem desteklenmiyor.", Map.of());
	}

	@ExceptionHandler(OptimisticLockingFailureException.class)
	ResponseEntity<ErrorResponse> handleLock(OptimisticLockingFailureException e) {
		return error(HttpStatus.CONFLICT, "CONFLICT", "Kayıt başka biri tarafından değiştirildi. Sayfayı yenileyip tekrar deneyin.", Map.of());
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	ResponseEntity<ErrorResponse> handleIntegrity(DataIntegrityViolationException e) {
		for (Throwable t = e; t != null; t = t.getCause()) {
			// Race on the customer unique index: the existing id is unknown here (the transaction is already aborted).
			if (t.getMessage() != null && t.getMessage().contains("uq_customer_country_normalized_name")) {
				return error(HttpStatus.CONFLICT, "DUPLICATE_CUSTOMER",
						"Bu ülkede aynı adla kayıtlı bir müşteri zaten var.", Map.of());
			}
		}
		log.warn("Data integrity violation", e);
		return error(HttpStatus.CONFLICT, "CONFLICT", "Değişiklik mevcut verilerle çakışıyor.", Map.of());
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ErrorResponse> handleOther(Exception e) {
		log.error("Unhandled error", e);
		return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Beklenmeyen bir hata oluştu.", Map.of());
	}

	private static ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message,
			Map<String, Object> details) {
		return ResponseEntity.status(status).body(new ErrorResponse(code, message, details));
	}
}
