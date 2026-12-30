import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';

import { ConverterComponent } from './converter.component';

describe('Converter', () => {
  let component: ConverterComponent;
  let fixture: ComponentFixture<ConverterComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ConverterComponent],
      providers: [provideHttpClient(), provideHttpClientTesting()]
    })
    .compileComponents();

    fixture = TestBed.createComponent(ConverterComponent);
    component = fixture.componentInstance;
    await fixture.whenStable();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('converts sizes, weights and currencies', () => {
    expect(component.convert(1, 'ft', 'm', component.sizeUnits)).toBeCloseTo(0.3048);
    expect(component.convert(1, 'lb', 'g', component.weightUnits)).toBeCloseTo(453.592);
    expect(component.currencyResult).toBeCloseTo(1 / 1.08);
    expect(component.sizeResult).toBeCloseTo(0.3048);
    expect(component.weightResult).toBeCloseTo(28.3495);
  });

  it('handles each temperature direction and identity conversion', () => {
    expect(component.temperatureResult).toBe(0);
    expect(component.convertTemperature(20, 'C', 'C')).toBe(20);
    expect(component.convertTemperature(32, 'F', 'C')).toBe(0);
    expect(component.convertTemperature(0, 'C', 'F')).toBe(32);
    expect(component.convertTemperature(5, 'K', 'C')).toBe(5);
  });

  it('switches unit pairs for every tab', () => {
    component.switchUnits('size');
    expect([component.sizeFrom, component.sizeTo]).toEqual(['m', 'ft']);
    component.switchUnits('weight');
    expect([component.weightFrom, component.weightTo]).toEqual(['g', 'oz']);
    component.switchUnits('currency');
    expect([component.currencyFrom, component.currencyTo]).toEqual(['EUR', 'USD']);
    component.switchUnits('temperature');
    expect([component.temperatureFrom, component.temperatureTo]).toEqual(['C', 'F']);
  });
});
