/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.sai.erp.master.dao;

import com.sai.erp.master.dto.VehicleAutoSuggestDto;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 *
 * @author HarshG
 */
@Repository
public class VehicleAutoSuggestRepository {

    @Autowired
    private NamedParameterJdbcTemplate namedParameterJdbcTemplate;

    public List<VehicleAutoSuggestDto> getVehicleSuggestions(String regNo) {

        String sql = "SELECT DISTINCT INSTANCE_NUMBER "
                + "FROM CSI_ITEM_INSTANCES "
                + "WHERE UPPER(INSTANCE_NUMBER) LIKE UPPER(:regNo) || '%' "
                + "ORDER BY INSTANCE_NUMBER";

        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("regNo", regNo);

        return namedParameterJdbcTemplate.query(sql, params,
                new RowMapper<VehicleAutoSuggestDto>() {

            @Override
            public VehicleAutoSuggestDto mapRow(ResultSet rs, int rowNum)
                    throws SQLException {

                VehicleAutoSuggestDto dto = new VehicleAutoSuggestDto();

                dto.setRegNo(rs.getString("INSTANCE_NUMBER"));

                return dto;
            }
        });
    }
}
