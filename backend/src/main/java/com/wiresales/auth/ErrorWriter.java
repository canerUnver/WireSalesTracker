package com.wiresales.auth;

import com.wiresales.common.ApiException;
import com.wiresales.common.ErrorResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Writes the standard error body from servlet filters, where {@code @RestControllerAdvice} does not apply. */
@Component
public class ErrorWriter {

	private final JsonMapper mapper;

	public ErrorWriter(JsonMapper mapper) {
		this.mapper = mapper;
	}

	public void write(HttpServletResponse response, ApiException e) throws IOException {
		response.setStatus(e.status().value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		mapper.writeValue(response.getOutputStream(), ErrorResponse.of(e));
	}
}
