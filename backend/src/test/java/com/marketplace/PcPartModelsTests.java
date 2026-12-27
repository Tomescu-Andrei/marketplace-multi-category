package com.marketplace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketplace.model.PcPartModels;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class PcPartModelsTests {
    @Test
    void matchesPythonForNewComponentsAndRequiresObservedSpecPairs() throws Exception {
        var mapper = new ObjectMapper();
        var models = new PcPartModels(mapper);
        TypeReference<Map<String, JsonNode>> type = new TypeReference<>() {};
        var cpu = mapper.readValue("""
                {"brand":"AMD","microarchitecture":"Zen 4","core_count":8,"base_clock_ghz":4.2,"tdp_w":120,
                 "part_model":"Ryzen 7 7800X3D"}
                """, type);
        var board = mapper.readValue("""
                {"brand":"Asus","socket":"AM4","chipset":"B550","board_format":"Micro ATX",
                 "memory_slots":4,"max_memory_gb":128}
                """, type);
        var ssd = mapper.readValue("""
                {"brand":"Crucial","capacity_gb":2000,"drive_format":"M.2-2280","drive_interface":"M.2 PCIe 4.0 X4",
                 "part_model":"P3 Plus"}
                """, type);
        var hdd = mapper.readValue("""
                {"brand":"Western Digital","capacity_gb":2000,"drive_format":"3.5",
                 "drive_interface":"SATA 6.0 Gb/s","rpm":7200}
                """, type);
        assertThat(models.catalogUsd("hdds", hdd).orElseThrow()).isCloseTo(123.41474303899898, within(1e-8));
        hdd.put("rpm", mapper.valueToTree(3000));
        assertThat(models.catalogUsd("hdds", hdd)).isEmpty();
        assertThat(models.catalogUsd("processors", cpu).orElseThrow()).isCloseTo(275.9502410717532, within(1e-8));
        var explanation = models.explain("processors", cpu).orElseThrow();
        assertThat(explanation.multipliers()).containsOnlyKeys(cpu.keySet());
        assertThat(explanation.multipliers().values().stream().reduce(explanation.baseUsd(), (a, b) -> a * b))
                .isCloseTo(explanation.usd(), within(1e-8));
        assertThat(models.catalogUsd("motherboards", board).orElseThrow()).isCloseTo(177.99717224593374, within(1e-8));
        assertThat(models.catalogUsd("ssds", ssd).orElseThrow()).isCloseTo(106.33666752724325, within(1e-8));
        cpu.put("brand", mapper.valueToTree("Intel"));
        board.put("socket", mapper.valueToTree("AM5"));
        ssd.put("drive_format", mapper.valueToTree("2.5"));
        assertThat(models.catalogUsd("processors", cpu)).isEmpty();
        assertThat(models.explain("processors", cpu)).isEmpty();
        assertThat(models.catalogUsd("motherboards", board)).isEmpty();
        assertThat(models.catalogUsd("ssds", ssd)).isEmpty();
    }

    @Test
    void matchesPythonBeforeCurrencyRoundingAndAbstainsOutsideTrainingRanges() throws Exception {
        var mapper = new ObjectMapper();
        var models = new PcPartModels(mapper);
        TypeReference<Map<String, JsonNode>> type = new TypeReference<>() {};
        var gpu = mapper.readValue("""
                {"brand":" sapphire ","gpu_model":"RX 9060 XT 16 GB"}
                """, type);
        var monitor = mapper.readValue("""
                {"brand":"KOORUI","screen_inches":24,"width_px":1920,"height_px":1080,
                 "refresh_hz":165,"panel_type":"IPS"}
                """, type);
        var ram = mapper.readValue("""
                {"brand":"G.Skill","ddr_type":"DDR5","speed_mts":6000,"modules":2,"module_gb":16}
                """, type);
        assertThat(models.catalogUsd("graphics-cards", gpu).orElseThrow()).isCloseTo(421.14924926872396, within(1e-8));
        assertThat(models.catalogUsd("monitors", monitor).orElseThrow()).isCloseTo(154.77623030118477, within(1e-8));
        assertThat(models.catalogUsd("ram", ram).orElseThrow()).isCloseTo(126.5335521421187, within(1e-8));
        assertThat(models.intervalFactor("ram")).isBetween(1.53, 1.54);
        var explanation = models.explain("ram", ram).orElseThrow();
        assertThat(explanation.multipliers()).containsOnlyKeys(ram.keySet());
        assertThat(explanation.multipliers().get("modules")).isEqualTo(1);
        assertThat(explanation.multipliers().values().stream().reduce(explanation.baseUsd(), (a, b) -> a * b))
                .isCloseTo(explanation.usd(), within(1e-8));
        assertThat(explanation.usd()).isEqualTo(models.catalogUsd("ram", ram).orElseThrow());
        monitor.put("refresh_hz", mapper.valueToTree(1000));
        assertThat(models.catalogUsd("monitors", monitor)).isEmpty();
        ram.put("ddr_type", mapper.valueToTree("DDR9"));
        assertThat(models.catalogUsd("ram", ram)).isEmpty();
        assertThat(models.explain("ram", ram)).isEmpty();
    }
}
