package com.elisei.youtube_outliers_agent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class YoutubeOutliersAgentApplication {

	public static void main(String[] args) {
		SpringApplication.run(YoutubeOutliersAgentApplication.class, args);
	}
}