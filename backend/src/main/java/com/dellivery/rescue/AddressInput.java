package com.dellivery.rescue;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record AddressInput(
        @NotBlank(message = "House number is required") String houseNo,
        @NotBlank(message = "Street or address line is required") String street,
        @NotBlank(message = "Landmark is required") String landmark,
        @NotBlank(message = "City is required") String city,
        @NotBlank @Pattern(regexp = "[1-9]\\d{5}", message = "Valid 6-digit pincode is required") String pincode
) {}
