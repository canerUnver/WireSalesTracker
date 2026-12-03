package com.wiresales.setting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "setting")
public class Setting {

	@Id
	@Column(name = "key", length = 100)
	private String key;

	@Column(name = "value", nullable = false, length = 500)
	private String value;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Column(name = "updated_by")
	private UUID updatedBy;

	protected Setting() {
	}

	public String getKey() {
		return key;
	}

	public String getValue() {
		return value;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public UUID getUpdatedBy() {
		return updatedBy;
	}

	public void change(String value, Instant now, UUID by) {
		this.value = value;
		this.updatedAt = now;
		this.updatedBy = by;
	}
}
