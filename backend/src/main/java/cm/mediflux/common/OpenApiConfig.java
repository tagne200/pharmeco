package cm.mediflux.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI medifluxOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("MediFlux Cameroun API")
                        .version("0.1.0")
                        .description("Prototype de portfolio — données fictives, pas un système officiel. "
                                + "Erreurs au format RFC 9457 avec un champ `code` stable (voir docs/api.md)."))
                .components(new Components().addSecuritySchemes("bearer",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }
}
