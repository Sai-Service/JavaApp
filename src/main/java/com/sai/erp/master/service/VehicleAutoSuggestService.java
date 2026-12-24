/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.sai.erp.master.service;

import com.sai.erp.master.dao.VehicleAutoSuggestRepository;
import com.sai.erp.master.dto.VehicleAutoSuggestDto;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 *
 * @author HarshG
 */
@Service
public class VehicleAutoSuggestService {

    @Autowired
    private VehicleAutoSuggestRepository repository;

    public List<VehicleAutoSuggestDto> getVehicleSuggestions(String regNo) {

        if (regNo == null || regNo.trim().length() < 5) {
            return new ArrayList<VehicleAutoSuggestDto>();
        }

        return repository.getVehicleSuggestions(regNo.trim());
    }
}