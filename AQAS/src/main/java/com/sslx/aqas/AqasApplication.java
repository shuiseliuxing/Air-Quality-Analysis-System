package com.sslx.aqas;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.sslx.aqas.mapper")
public class AqasApplication {

    public static void main(String[] args) {
        SpringApplication.run(AqasApplication.class, args);
    }

}
