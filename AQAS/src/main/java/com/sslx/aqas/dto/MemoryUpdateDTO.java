package com.sslx.aqas.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MemoryUpdateDTO {

    @Size(max = 800, message = "记忆不能超过800字")
    private String memory;
}