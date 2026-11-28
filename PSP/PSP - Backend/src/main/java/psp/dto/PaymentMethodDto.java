package psp.dto;

import psp.model.PaymentMethod;

import java.util.UUID;

public record PaymentMethodDto(UUID id, String code, String name, boolean active) {
	public static PaymentMethodDto from(PaymentMethod p) {
		return new PaymentMethodDto(p.getId(), p.getCode(), p.getName(), p.isActive());
	}
}
