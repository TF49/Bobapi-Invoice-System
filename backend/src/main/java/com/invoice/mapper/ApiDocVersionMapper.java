package com.invoice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.invoice.entity.ApiDocVersion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ApiDocVersionMapper extends BaseMapper<ApiDocVersion> {

    /** 取消所有版本的「当前版本」标记 */
    @Update("UPDATE api_doc_version SET is_current = 0 WHERE is_current = 1")
    int clearCurrent();
}
