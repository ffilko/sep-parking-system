package psp.dto;

public record ClientPaymentMethodDto(String code, String name, boolean subscribed,
                                     boolean active, boolean configured) {}