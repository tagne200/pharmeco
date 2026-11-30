package cm.mediflux;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * MediFlux Cameroun — prototype de portfolio de suivi de stocks de produits de santé.
 * Toutes les données sont fictives ; ce n'est pas un système officiel.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MedifluxApplication {

    public static void main(String[] args) {
        SpringApplication.run(MedifluxApplication.class, args);
    }
}
