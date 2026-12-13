package com.gagan.microservices.apigateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ApiGatewayConfiguration {

    // Where each route forwards to the lb:// defaults look the service up in Eureka (Docker Compose setup).
    // In Kubernetes there is no Eureka: set these to the Kubernetes Service URL, e.g. http://currency-exchange:8000.
    @Value("${CURRENCY_EXCHANGE_ROUTE_URI:lb://currency-exchange}")
    String currencyExchangeUri;

    @Value("${CURRENCY_CONVERSION_ROUTE_URI:lb://currency-conversion}")
    String currencyConversionUri;

    @Bean
    public RouteLocator gatewayRouter(RouteLocatorBuilder builder) {
        // The '/get' Url is just for demo purpose, how you can add additional data at the Gateway
        return builder.routes()
                .route(p -> p.path("/get")
                        .filters(f -> f.addRequestHeader("myHeader", "myUrl")
                                .addRequestParameter("myParam", "myValue"))
                        .uri("http://httpbin.org:80"))
                .route(p -> p.path("/currency-exchange/**")
                        .uri(currencyExchangeUri)) // lb:// asks the Eureka Naming Server for this service's location and load balances
                .route(p -> p.path("/currency-conversion/**")
                        .uri(currencyConversionUri))
                .route(p -> p.path("/currency-conversion-proxy/**")
                        .filters(f -> f.rewritePath("/currency-conversion-proxy/(?<segment>.*)", "/currency-conversion-feign/${segment}"))
                        .uri(currencyConversionUri)) // This route is just an example how you can do Url rewriting
                .build();
    }
}
