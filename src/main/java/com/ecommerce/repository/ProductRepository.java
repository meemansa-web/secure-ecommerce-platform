package com.ecommerce.repository;

import com.ecommerce.entity.Product;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {

    @EntityGraph(attributePaths = {"category", "vendor"})
    List<Product> findByActiveTrue();

    @EntityGraph(attributePaths = {"category", "vendor"})
    List<Product> findByVendorId(Long vendorId);

    @EntityGraph(attributePaths = {"category", "vendor"})
    List<Product> findByCategoryIdAndActiveTrue(Long categoryId);
}
