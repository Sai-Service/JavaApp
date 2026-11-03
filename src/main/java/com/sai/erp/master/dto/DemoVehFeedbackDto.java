/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.sai.erp.master.dto;

/**
 *
 * @author HarshG
 */
public class DemoVehFeedbackDto {
    
    private String enqNo;
    private String feedback;
    private String updatedBy;

    public DemoVehFeedbackDto() {
    }

    public String getEnqNo() {
        return enqNo;
    }

    public void setEnqNo(String enqNo) {
        this.enqNo = enqNo;
    }

    public String getFeedback() {
        return feedback;
    }

    public void setFeedback(String feedback) {
        this.feedback = feedback;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }
    
    
    
}
