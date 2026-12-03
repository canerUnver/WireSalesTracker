package com.wiresales.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** A contact person of a customer (the single contact fields on the customer stay as they are). */
@Entity
@Table(name = "customer_contact")
public class CustomerContact {

	public enum Role {
		PURCHASING, FINANCE, LOGISTICS, OWNER, OTHER
	}

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Column(name = "customer_id", nullable = false)
	UUID customerId;

	@Column(nullable = false, length = 120)
	String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	Role role;

	@Column(length = 200)
	String email;

	@Column(length = 40)
	String phone;

	@Column(nullable = false)
	boolean whatsapp;

	@Column(length = 10)
	String language;

	@Column(name = "is_primary", nullable = false)
	boolean primary;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Version
	int version;

	protected CustomerContact() {
	}

	CustomerContact(UUID customerId, Instant now) {
		this.customerId = customerId;
		this.createdAt = now;
		this.updatedAt = now;
	}
}
