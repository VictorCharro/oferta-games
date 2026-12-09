package com.ofertagames.backend.configuracao;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Component;

/**
 * Pega cedo o erro "No default constructor found": todo bean com mais de um construtor
 * precisa de exatamente um marcado com @Autowired (os testes instanciam a mao e nao notam).
 */
class ConstrutoresDosBeansTest {

  @Test
  void beansComVariosConstrutoresTemExatamenteUmAutowired() throws Exception {
    var scanner = new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class)); // inclui Service, RestController, Configuration
    List<String> problemas = new ArrayList<>();
    int verificados = 0;
    for (BeanDefinition def : scanner.findCandidateComponents("com.ofertagames.backend")) {
      Class<?> tipo = Class.forName(def.getBeanClassName());
      Constructor<?>[] construtores = tipo.getDeclaredConstructors();
      verificados++;
      if (construtores.length <= 1) {
        continue;
      }
      long marcados = java.util.Arrays.stream(construtores).filter(c -> c.isAnnotationPresent(Autowired.class)).count();
      boolean temPadrao = java.util.Arrays.stream(construtores).anyMatch(c -> c.getParameterCount() == 0);
      if (marcados != 1 && !temPadrao) {
        problemas.add(tipo.getName() + " tem " + construtores.length + " construtores e " + marcados + " com @Autowired");
      }
    }
    assertThat(verificados).as("beans encontrados").isGreaterThan(20);
    assertThat(problemas).isEmpty();
  }
}
