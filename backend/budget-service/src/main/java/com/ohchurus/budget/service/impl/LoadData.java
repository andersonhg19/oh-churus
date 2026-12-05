package com.ohchurus.budget.service.impl;

import com.ohchurus.budget.entity.Category;
import com.ohchurus.budget.enums.CategoryType;
import com.ohchurus.budget.repository.CategoryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Semilla de DESARROLLO: solo las categorias del usuario demo (id 2), que usan
 * las pruebas de Karate. Nunca lleva datos de personas reales: el repositorio
 * es publico. En produccion esta apagada (app.seed-data-enabled=false).
 */
@Slf4j
@Component
public class LoadData implements CommandLineRunner {

    private final CategoryRepository categoryRepository;

    @Value("${app.seed-data-enabled:true}")
    private boolean seedDataEnabled;

    public LoadData(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @Override
    public void run(String... args) {
        if (seedDataEnabled) {
            seedData();
        }
    }

    private void seedData() {
        if (categoryRepository.count() > 0) {
            log.info("Data already exists, skipping seed");
            return;
        }

        seedDemoCategories();
    }

    // ================================================================
    // DEMO USER (userId=2) - categorias para pruebas Karate
    // ================================================================
    private void seedDemoCategories() {
        Long uid = 2L;

        Category salario = saveCat(uid, "Salario", null, CategoryType.INCOME, "wallet", "#4CAF50");
        saveCat(uid, "Salario principal", salario.getId(), CategoryType.INCOME, "briefcase", "#66BB6A");
        saveCat(uid, "Freelance", salario.getId(), CategoryType.INCOME, "laptop", "#81C784");

        Category inversiones = saveCat(uid, "Inversiones", null, CategoryType.INCOME, "trending-up", "#2196F3");
        saveCat(uid, "Dividendos", inversiones.getId(), CategoryType.INCOME, "bar-chart", "#42A5F5");
        saveCat(uid, "Intereses", inversiones.getId(), CategoryType.INCOME, "percent", "#64B5F6");

        Category vivienda = saveCat(uid, "Vivienda", null, CategoryType.EXPENSE, "home", "#F44336");
        saveCat(uid, "Arriendo", vivienda.getId(), CategoryType.EXPENSE, "key", "#EF5350");
        saveCat(uid, "Servicios publicos", vivienda.getId(), CategoryType.EXPENSE, "zap", "#E57373");
        saveCat(uid, "Mantenimiento", vivienda.getId(), CategoryType.EXPENSE, "tool", "#EF9A9A");

        Category alimentacion = saveCat(uid, "Alimentacion", null, CategoryType.EXPENSE, "shopping-cart", "#FF9800");
        saveCat(uid, "Mercado", alimentacion.getId(), CategoryType.EXPENSE, "shopping-bag", "#FFA726");
        saveCat(uid, "Restaurantes", alimentacion.getId(), CategoryType.EXPENSE, "coffee", "#FFB74D");

        Category transporte = saveCat(uid, "Transporte", null, CategoryType.EXPENSE, "truck", "#9C27B0");
        saveCat(uid, "Combustible", transporte.getId(), CategoryType.EXPENSE, "droplet", "#AB47BC");
        saveCat(uid, "Transporte publico", transporte.getId(), CategoryType.EXPENSE, "navigation", "#BA68C8");

        Category entretenimiento = saveCat(uid, "Entretenimiento", null, CategoryType.EXPENSE, "film", "#E91E63");
        saveCat(uid, "Suscripciones", entretenimiento.getId(), CategoryType.EXPENSE, "tv", "#EC407A");
        saveCat(uid, "Salidas", entretenimiento.getId(), CategoryType.EXPENSE, "music", "#F06292");

        Category educacion = saveCat(uid, "Educacion", null, CategoryType.EXPENSE, "book", "#00BCD4");
        saveCat(uid, "Matricula", educacion.getId(), CategoryType.EXPENSE, "award", "#26C6DA");
        saveCat(uid, "Materiales", educacion.getId(), CategoryType.EXPENSE, "bookmark", "#4DD0E1");

        Category salud = saveCat(uid, "Salud", null, CategoryType.EXPENSE, "heart", "#795548");
        saveCat(uid, "Medicamentos", salud.getId(), CategoryType.EXPENSE, "thermometer", "#8D6E63");
        saveCat(uid, "Consultas", salud.getId(), CategoryType.EXPENSE, "activity", "#A1887F");

        log.info("Seed: 25 demo categories");
    }

    // ================================================================
    // HELPERS
    // ================================================================
    private Category saveCat(Long userId, String name, Long parentId, CategoryType type, String icon, String color) {
        return categoryRepository.save(Category.builder()
                .userId(userId).name(name).parentId(parentId)
                .type(type).icon(icon).color(color).active(true).build());
    }

}
