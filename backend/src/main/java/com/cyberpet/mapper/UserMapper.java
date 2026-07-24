package com.cyberpet.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cyberpet.model.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * User 表 Mapper 接口。
 * 继承 MyBatis-Plus BaseMapper，自动获得 CRUD 方法。
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
