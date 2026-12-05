package com.orderflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class OrderflowApplication {

	public static void main(String[] args) {
		if ("restartedMain".equals(Thread.currentThread().getName())) {
			System.out.print("\u001b[H\u001b[2J\u001b[3J");
			System.out.flush();
		}
		SpringApplication.run(OrderflowApplication.class, args);
	}

}
