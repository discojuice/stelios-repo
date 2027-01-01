package com.example.demo.controller;

import com.example.demo.dto.StockPurchaseRequest;
import com.example.demo.entity.StockPurchase;
import com.example.demo.service.StockPurchaseService;
import com.example.demo.service.StockSaleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/stocks/purchases")
@CrossOrigin(origins = {"http://localhost:4200", "https://myproject-1-vf3w.onrender.com"})
public class StockPurchaseController {
    private final StockPurchaseService service;
    private final StockSaleService saleService;

    @Autowired
    public StockPurchaseController(StockPurchaseService service, StockSaleService saleService) {
        this.service = service;
        this.saleService = saleService;
    }

    public StockPurchaseController(StockPurchaseService service) {
        this(service, null);
    }

    @GetMapping
    public List<StockPurchase> all() {
        return service.findAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public StockPurchase create(@RequestBody StockPurchaseRequest request) {
        return service.create(request);
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.CREATED)
    public List<StockPurchase> importLegacy(@RequestBody List<StockPurchaseRequest> requests) {
        return service.importLegacy(requests);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteForSymbol(@RequestParam String symbol) {
        service.deleteAllForSymbol(symbol);
        if (saleService != null) saleService.deleteAllForSymbol(symbol);
    }
}
