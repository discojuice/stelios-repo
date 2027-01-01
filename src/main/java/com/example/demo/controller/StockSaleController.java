package com.example.demo.controller;

import com.example.demo.dto.StockSaleRequest;
import com.example.demo.entity.StockSale;
import com.example.demo.service.StockSaleService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/stocks/sales")
@CrossOrigin(origins = {"http://localhost:4200", "https://myproject-1-vf3w.onrender.com"})
public class StockSaleController {
    private final StockSaleService service;

    public StockSaleController(StockSaleService service) {
        this.service = service;
    }

    @GetMapping
    public List<StockSale> all() {
        return service.findAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StockSale create(@RequestBody StockSaleRequest request) {
        return service.create(request);
    }
}
