package com.dzc.expressagent.express.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.AllArgsConstructor;
import lombok.Data;

/** 承运商表实体（express_carriers）。字典数据，被运单引用；停用保留记录。 */
@Data
@AllArgsConstructor
@Table("express_carriers")
public class Carrier {

    @Id
    @Column(comment = "承运商编码，行业通用小写码，如 sf / yto / jd / zto")
    private String code;

    @Column(comment = "承运商名称，如 顺丰速运")
    private String name;

    @Column(comment = "是否启用；false 停用（历史运单仍可引用）")
    private Boolean active;
}
