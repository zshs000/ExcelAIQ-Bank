package com.zhoushuo.eaqb.user.biz.domain.mapper;



import com.zhoushuo.eaqb.user.biz.domain.dataobject.RoleDO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface RoleDOMapper {
    int deleteByPrimaryKey(Long id);

    int insert(RoleDO record);

    int insertSelective(RoleDO record);

    RoleDO selectByPrimaryKey(Long id);

    int updateByPrimaryKeySelective(RoleDO record);

    int updateByPrimaryKey(RoleDO record);

    List<RoleDO> selectEnabledList();

    List<String> selectEnabledKeysByUserId(@Param("userId") Long userId);
}
