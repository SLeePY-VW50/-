package com.campus.lab.resource.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record SaveSeatRequest(
        @NotBlank @Size(max = 32) String seatCode,
        @NotBlank @Size(max = 32) String zoneCode,
        @NotNull @Positive Integer seatIndex,
        @NotBlank @Size(max = 32) String specLevel,
        @NotNull Boolean nearWindow) {
}
