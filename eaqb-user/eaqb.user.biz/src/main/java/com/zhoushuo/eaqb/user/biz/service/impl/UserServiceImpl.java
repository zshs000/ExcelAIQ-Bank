package com.zhoushuo.eaqb.user.biz.service.impl;

import com.alibaba.nacos.shaded.com.google.common.base.Preconditions;
import com.zhoushuo.eaqb.user.biz.rpc.DistributedIdGeneratorRpcService;
import com.zhoushuo.eaqb.user.dto.req.FindUserByPhoneReqDTO;
import com.zhoushuo.eaqb.user.dto.req.RegisterUserReqDTO;
import com.zhoushuo.eaqb.user.biz.constant.RedisKeyConstants;
import com.zhoushuo.eaqb.user.biz.constant.RoleConstants;
import com.zhoushuo.eaqb.user.biz.domain.dataobject.UserDO;
import com.zhoushuo.eaqb.user.biz.domain.dataobject.UserRoleDO;
import com.zhoushuo.eaqb.user.biz.domain.mapper.RoleDOMapper;
import com.zhoushuo.eaqb.user.biz.domain.mapper.UserDOMapper;
import com.zhoushuo.eaqb.user.biz.domain.mapper.UserRoleDOMapper;
import com.zhoushuo.eaqb.user.biz.enums.ResponseCodeEnum;
import com.zhoushuo.eaqb.user.biz.enums.SexEnum;
import com.zhoushuo.eaqb.user.biz.model.vo.UpdateUserInfoReqVO;
import com.zhoushuo.eaqb.user.biz.rpc.OssRpcService;
import com.zhoushuo.eaqb.user.biz.service.UserService;
import com.zhoushuo.eaqb.user.biz.util.ImageUploadValidator;
import com.zhoushuo.eaqb.user.dto.req.UpdateUserPasswordReqDTO;
import com.zhoushuo.eaqb.user.dto.resp.AdminUserListRspDTO;
import com.zhoushuo.eaqb.user.dto.resp.CurrentUserCredentialRspDTO;
import com.zhoushuo.eaqb.user.dto.resp.CurrentUserProfileRspDTO;
import com.zhoushuo.eaqb.user.dto.resp.FindUserByPhoneRspDTO;
import com.zhoushuo.framework.biz.context.holder.LoginUserContextHolder;
import com.zhoushuo.framework.common.enums.DeletedEnum;
import com.zhoushuo.framework.common.enums.StatusEnum;
import com.zhoushuo.framework.common.exception.BizException;
import com.zhoushuo.framework.common.response.Response;
import com.zhoushuo.framework.common.util.JsonUtils;
import com.zhoushuo.framework.common.util.ParamUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
public class UserServiceImpl implements UserService {
    @Resource
    private UserDOMapper userDOMapper;
    @Resource
    private OssRpcService ossRpcService;

    @Resource
    private UserRoleDOMapper userRoleDOMapper;
    @Resource
    private RoleDOMapper roleDOMapper;
    @Resource
    private RedisTemplate<String, Object> redisTemplate;
    @Resource
    private TransactionTemplate transactionTemplate;

    @Resource
    private DistributedIdGeneratorRpcService distributedIdGeneratorRpcService;

    @Resource
    private PasswordEncoder passwordEncoder;

    /**
     * 更新用户信息
     *
     * @param updateUserInfoReqVO
     * @return
     */
    @Override
    public Response<?> updateUserInfo(UpdateUserInfoReqVO updateUserInfoReqVO) {
        UserDO userDO = new UserDO();
        // 设置当前需要更新的用户 ID
        userDO.setId(LoginUserContextHolder.getUserId());
        // 标识位：是否需要更新
        boolean needUpdate = false;

        // 头像
        MultipartFile avatarFile = updateUserInfoReqVO.getAvatar();

        if (Objects.nonNull(avatarFile)) {
            ImageUploadValidator.validate(avatarFile);
        }

        // 昵称
        String nickname = updateUserInfoReqVO.getNickname();
        if (StringUtils.isNotBlank(nickname)) {
            Preconditions.checkArgument(ParamUtils.checkNickname(nickname), ResponseCodeEnum.NICK_NAME_VALID_FAIL.getErrorMessage());
            userDO.setNickname(nickname);
            needUpdate = true;
        }

        // 题库系统号
        String eaqbId = updateUserInfoReqVO.getEaqbId();
        if (StringUtils.isNotBlank(eaqbId)) {
            Preconditions.checkArgument(ParamUtils.checkEaqbId(eaqbId), ResponseCodeEnum.EAQB_ID_VALID_FAIL.getErrorMessage());
            userDO.setEaqbId(eaqbId);
            needUpdate = true;
        }

        // 性别
        Integer sex = updateUserInfoReqVO.getSex();
        if (Objects.nonNull(sex)) {
            Preconditions.checkArgument(SexEnum.isValid(sex), ResponseCodeEnum.SEX_VALID_FAIL.getErrorMessage());
            userDO.setSex(sex);
            needUpdate = true;
        }

        // 生日
        LocalDate birthday = updateUserInfoReqVO.getBirthday();
        if (Objects.nonNull(birthday)) {
            userDO.setBirthday(birthday);
            needUpdate = true;
        }

        // 个人简介
        String introduction = updateUserInfoReqVO.getIntroduction();
        if (StringUtils.isNotBlank(introduction)) {
            Preconditions.checkArgument(ParamUtils.checkLength(introduction, 100), ResponseCodeEnum.INTRODUCTION_VALID_FAIL.getErrorMessage());
            userDO.setIntroduction(introduction);
            needUpdate = true;
        }

        // 背景图
        MultipartFile backgroundImgFile = updateUserInfoReqVO.getBackgroundImg();
        if (Objects.nonNull(backgroundImgFile)) {
            ImageUploadValidator.validate(backgroundImgFile);
        }

        // 本地校验全部通过后再上传，避免无效请求覆盖已有图片。
        if (Objects.nonNull(avatarFile)) {
            String avatarObjectKey = ossRpcService.uploadAvatar(avatarFile);
            log.info("==> 调用 oss 服务成功，上传头像，objectKey：{}", avatarObjectKey);
            userDO.setAvatarObjectKey(avatarObjectKey);
            needUpdate = true;
        }

        if (Objects.nonNull(backgroundImgFile)) {
            String backgroundImgObjectKey = ossRpcService.uploadBackground(backgroundImgFile);
            log.info("==> 调用 oss 服务成功，上传背景图，objectKey：{}", backgroundImgObjectKey);


            userDO.setBackgroundImgObjectKey(backgroundImgObjectKey);
            needUpdate = true;
        }

        if (needUpdate) {
            // 更新用户信息
            userDO.setUpdateTime(LocalDateTime.now());
            userDOMapper.updateByPrimaryKeySelective(userDO);
        }
        return Response.success();
    }

    /**
     * 用户注册
     *
     * @param registerUserReqDTO
     * @return
     */
    @Override
    public Response<Long> register(RegisterUserReqDTO registerUserReqDTO) {
        String phone = registerUserReqDTO.getPhone();
        UserDO existingUser = activeUserOrNull(userDOMapper.selectByPhone(phone));
        if (existingUser != null) {
            return reuseUser(existingUser.getId());
        }

        String eaqbId = distributedIdGeneratorRpcService.getEaqbId();
        Long userId = Long.valueOf(distributedIdGeneratorRpcService.getUserId());
        List<String> roles;
        try {
            roles = transactionTemplate.execute(status -> createUser(phone, eaqbId, userId));
        } catch (DuplicateKeyException ex) {
            // 等本次写入回滚后再查，避免读到本事务尚未绑定角色的用户。
            UserDO concurrentCreatedUser = activeUserOrNull(userDOMapper.selectByPhone(phone));
            if (concurrentCreatedUser == null) {
                throw ex;
            }
            return reuseUser(concurrentCreatedUser.getId());
        }
        redisTemplate.opsForValue().set(RedisKeyConstants.buildUserRoleKey(userId), JsonUtils.toJsonString(roles));
        return Response.success(userId);
    }

    private Response<Long> reuseUser(Long userId) {
        // 注册提交后如果 Redis 写入失败，重试时从已提交的关联表恢复角色。
        String key = RedisKeyConstants.buildUserRoleKey(userId);
        if (!Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
            List<String> roles = roleDOMapper.selectEnabledKeysByUserId(userId);
            if (!roles.isEmpty()) {
                redisTemplate.opsForValue().setIfAbsent(key, JsonUtils.toJsonString(roles));
            }
        }
        return Response.success(userId);
    }

    /**
     * 根据手机号查询用户信息
     *
     * @param  findUserByPhoneReqDTO
     * @return
     */
    @Override
    public Response<FindUserByPhoneRspDTO> findByPhone(FindUserByPhoneReqDTO findUserByPhoneReqDTO) {
        String phone = findUserByPhoneReqDTO.getPhone();

        // 根据手机号查询用户信息
        UserDO userDO = activeUserOrNull(userDOMapper.selectByPhone(phone));

        // 判空
        if (Objects.isNull(userDO)) {
            throw new BizException(ResponseCodeEnum.USER_NOT_FOUND);
        }


        // 构建返参
        FindUserByPhoneRspDTO findUserByPhoneRspDTO = FindUserByPhoneRspDTO.builder()
                .id(userDO.getId())
                .passwordHash(userDO.getPassword())
                .build();

        return Response.success(findUserByPhoneRspDTO);
    }

    @Override
    public Response<CurrentUserCredentialRspDTO> getCurrentUserCredential() {
        Long userId = LoginUserContextHolder.getUserId();
        UserDO userDO = getActiveUserById(userId);

        CurrentUserCredentialRspDTO currentUserPhoneRspDTO = CurrentUserCredentialRspDTO.builder()
                .id(userDO.getId())
                .phone(userDO.getPhone())
                .build();
        return Response.success(currentUserPhoneRspDTO);
    }

    @Override
    public Response<CurrentUserProfileRspDTO> getCurrentUserProfile() {
        Long userId = LoginUserContextHolder.getUserId();
        UserDO userDO = getActiveUserById(userId);

        CurrentUserProfileRspDTO profile = CurrentUserProfileRspDTO.builder()
                .id(userDO.getId())
                .phone(userDO.getPhone())
                .eaqbId(userDO.getEaqbId())
                .nickname(userDO.getNickname())
                .sex(userDO.getSex())
                .birthday(userDO.getBirthday())
                .introduction(userDO.getIntroduction())
                .avatarUrl(signImageViewUrlOrNull(userDO.getAvatarObjectKey()))
                .backgroundImgUrl(signImageViewUrlOrNull(userDO.getBackgroundImgObjectKey()))
                .build();
        return Response.success(profile);
    }

    /**
     * 更新密码
     *
     * @param updateUserPasswordReqDTO
     * @return
     */
    @Override
    public Response<?> updatePassword(UpdateUserPasswordReqDTO updateUserPasswordReqDTO) {
        // 获取当前请求对应的用户 ID
        Long userId = LoginUserContextHolder.getUserId();
        getActiveUserById(userId);
        log.info("修改密码开始，用户：{}", userId);
        String encodePassword = passwordEncoder.encode(updateUserPasswordReqDTO.getPassword());
        int updatedRows = userDOMapper.updatePasswordByIdIfActive(userId, encodePassword, LocalDateTime.now());
        if (updatedRows <= 0) {
            throw new BizException(ResponseCodeEnum.PASSWORD_UPDATE_FAILED);
        }

        return Response.success();
    }

    @Override
    public Response<List<AdminUserListRspDTO>> listUsersForAdmin() {
        List<UserDO> userDOS = userDOMapper.selectAdminUserList();

        List<AdminUserListRspDTO> users = userDOS.stream()
                .map(user -> AdminUserListRspDTO.builder()
                        .id(user.getId())
                        .eaqbId(user.getEaqbId())
                        .nickname(user.getNickname())
                        .phone(user.getPhone())
                        .status(user.getStatus())
                        .createTime(user.getCreateTime())
                        .build())
                .toList();

        return Response.success(users);
    }

    private List<String> createUser(String phone, String eaqbId, Long userId) {
        UserDO userDO = UserDO.builder()
                .id(userId)
                .phone(phone)
                .eaqbId(eaqbId)
                // 验证码登录自动注册的新用户默认不初始化密码，避免产生可枚举的默认口令。
                .password(StringUtils.EMPTY)
                .nickname("题库系统" + eaqbId)
                .status(StatusEnum.ENABLE.getValue())
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .isDeleted(DeletedEnum.NO.getValue())
                .build();
        userDOMapper.insert(userDO);

        UserRoleDO userRoleDO = UserRoleDO.builder()
                .userId(userId)
                .roleId(RoleConstants.COMMON_USER_ROLE_ID)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .isDeleted(DeletedEnum.NO.getValue())
                .build();
        userRoleDOMapper.insert(userRoleDO);

        List<String> roles = roleDOMapper.selectEnabledKeysByUserId(userId);
        if (roles.isEmpty()) {
            throw new IllegalStateException("新用户的默认角色不可用，userId=" + userId);
        }
        return roles;
    }

    private UserDO getActiveUserById(Long userId) {
        UserDO userDO = userDOMapper.selectByPrimaryKey(userId);
        if (Objects.isNull(userDO) || Boolean.TRUE.equals(userDO.getIsDeleted())) {
            throw new BizException(ResponseCodeEnum.USER_NOT_FOUND);
        }
        return userDO;
    }

    private UserDO activeUserOrNull(UserDO userDO) {
        if (Objects.isNull(userDO) || Boolean.TRUE.equals(userDO.getIsDeleted())) {
            return null;
        }
        return userDO;
    }

    private String signImageViewUrlOrNull(String objectKey) {
        if (StringUtils.isBlank(objectKey)) {
            return null;
        }
        return ossRpcService.getImageViewUrl(objectKey);
    }
}
