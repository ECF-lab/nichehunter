package com.elisei.youtube_outliers_agent;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "NICHE_TEST_DB", matches = "si")
@SpringBootTest
class YoutubeOutliersAgentApplicationTests {

	@Test
	void contextLoads() {
	}

}
