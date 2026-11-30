package com.lmtung.api_gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.config.GatewayProperties;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "eureka.client.enabled=false")
class ApiGatewayApplicationTests {

	@Autowired
	private GatewayProperties gatewayProperties;

	@Test
	void contextLoadsAndRoutesAreConfigured() {
		assertThat(gatewayProperties.getRoutes())
				.extracting(route -> route.getId()
						+ "->" + route.getUri()
						+ ":" + route.getPredicates().getFirst().getName()
						+ "=" + route.getPredicates().getFirst().getArgs().values())
				.containsExactly(
						"product-service->lb://product-service:Path=[/api/products/**]",
						"order-service->lb://order-service:Path=[/api/orders/**]",
						"inventory-service->lb://inventory-service:Path=[/api/inventory/**]",
						"discovery-server->http://localhost:8761:Path=[/eureka/web]",
						"discovery-server-static->http://localhost:8761:Path=[/eureka/**]"
				);
		assertThat(gatewayProperties.getRoutes().get(3).getFilters())
				.extracting(filter -> filter.getName() + "=" + filter.getArgs().values())
				.containsExactly("SetPath=[/]");
	}

}
