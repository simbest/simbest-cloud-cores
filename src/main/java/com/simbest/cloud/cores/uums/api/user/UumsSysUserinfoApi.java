/*
 * 版权所有 © 北京晟壁科技有限公司 2008-2027。保留一切权利!
 */

package com.simbest.cloud.cores.uums.api.user;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.lang.Dict;
import cn.hutool.core.util.ObjectUtil;
import com.fasterxml.jackson.core.type.TypeReference;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Maps;

import com.simbest.boot.security.*;
import com.simbest.cloud.cores.base.web.request.ReqHeader;
import com.simbest.cloud.cores.component.distributed.lock.AppRuntimeMaster;
import com.simbest.cloud.cores.config.AppConfig;
import com.simbest.cloud.cores.constants.ApplicationConstants;
import com.simbest.cloud.cores.constants.AuthoritiesConstants;
import com.simbest.cloud.cores.json.JacksonUtils;
import com.simbest.cloud.cores.redis.RedisUtil;
import com.simbest.cloud.cores.response.ApiRequestHandle;
import com.simbest.cloud.cores.response.JsonResponse;
import com.simbest.cloud.cores.security.service.IAuthUserCacheService;
import com.simbest.cloud.cores.security.utils.LoginUtils;
import com.simbest.cloud.cores.security.utils.SecurityUtils;
import com.simbest.cloud.cores.utils.encrypt.RsaEncryptor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.simbest.cloud.cores.constants.AuthoritiesConstants.SSO_AUTH_HADMIN;


/**
 * <strong>Title : SysAppController</strong><br>
 * <strong>Description : </strong><br>
 * <strong>Create on : 2018/5/26/026</strong><br>
 * <strong>Modify on : 2018/5/26/026</strong><br>
 * <strong>Copyright (C) Ltd.</strong><br>
 *
 * @author LM liumeng@simbest.com.cn
 * @version <strong>V1.0.0</strong><br>
 *          <strong>修改历史:</strong><br>
 *          修改人 修改日期 修改描述<br>
 *          -------------------------------------------<br>
 */

@SuppressWarnings("All")
@Component
@Slf4j
public class UumsSysUserinfoApi {

    private static final String USER_MAPPING = "/action/user/user/";

    private static final String SSO = "/sso";

    private static final String SSO_NEW = "sso/";

    public static final String UUMS_USER_DETAILS = "details";
    public static final String UUMS_USER_USERNAME = "USERNAME";

    @Autowired
    private AppConfig config;

    @Autowired
    private RsaEncryptor encryptor;

    @Autowired
    private RestTemplate restTemplate;
    @Autowired
    private ApiRequestHandle<SimpleUser> simpleUserApiHandle;

    @Autowired
    private ApiRequestHandle<Set<SimpleUser>> setSimpleUserApiHandle;

    @Autowired
    private ApiRequestHandle<Set<String>> setStrApiHandle;

    @Autowired
    private ApiRequestHandle<List<UserOrgTree>> userOrgTreeApiHandle;

    @Autowired
    private ApiRequestHandle<Set<UserOrgTree>> userOrgTreeSetApiHandle;

    @Autowired
    private ApiRequestHandle<Map<String,Object>> mapUserApiHandlemapUserApiHandle;

    @Autowired
    private LoginUtils loginUtils;

    @Autowired
    private IAuthUserCacheService authUserCacheService;

    @Autowired
    private AppRuntimeMaster appRuntimeMaster;

    // SSO 的 appcode 与业务查询用的 appCode 分开处理，仅身份字段使用 RSA。
    private Map<String, String> identityParams(String field, String source, String appcode) {
        String identity = config.resolveRsaAppcode(appcode);
        Map<String, String> params = new LinkedHashMap<>();
        params.put(field, encryptor.encryptForApp(source, identity));
        params.put(AuthoritiesConstants.SSO_API_APP_CODE, identity);
        return params;
    }

    private Map<String, String> loginParams(String loginUser, String appcode) {
        return identityParams(AuthoritiesConstants.SSO_API_USERNAME, loginUser, appcode);
    }

    private Map<String, String> keywordParams(String keyword, IAuthService.KeyType keytype, String appcode) {
        Map<String, String> params = identityParams(AuthoritiesConstants.SSO_API_KEYWORD, keyword, appcode);
        params.put(AuthoritiesConstants.SSO_API_KEYTYPE, String.valueOf(keytype));
        return params;
    }

    private Map<String, String> pagedLoginParams(String loginUser, String appcode, int page, int size,
                                                String direction, String properties) {
        Map<String, String> params = loginParams(loginUser, appcode);
        params.put("page", String.valueOf(page));
        params.put("size", String.valueOf(size));
        params.put("direction", direction);
        params.put("properties", properties);
        return params;
    }

    // 用 URI 重载发送已编码的查询串，避免字符串模板再次转义密文中的 %2B。
    private URI userUri(String path, Map<String, String> query) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(config.getUumsAddress() + USER_MAPPING + path);
        query.forEach((name, value) -> builder.queryParam(name, UriUtils.encode(String.valueOf(value), StandardCharsets.UTF_8)));
        return builder.build(true).toUri();
    }

    private JsonResponse postJson(String path, Map<String, String> query, String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        try {
            String body = restTemplate.postForObject(userUri(path, query), new HttpEntity<>(json, headers), String.class);
            return body == null ? null : JacksonUtils.getMapper().readValue(body, JsonResponse.class);
        } catch (IOException | RuntimeException ex) {
            log.error("UUMS 请求 {} 失败，异常类型 {}", path, ex.getClass().getSimpleName());
            return null;
        }
    }

    private JsonResponse postForm(String path, Map<String, String> params) {
        return postForm(path, Collections.emptyMap(), params);
    }

    private JsonResponse postForm(String path, Map<String, String> query, Map<String, String> params) {
        // 与原表单一致，忽略 null，保留空串，由 FormHttpMessageConverter 编码一次。
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        params.forEach((name, value) -> {
            if (value != null) {
                form.add(name, value);
            }
        });
        try {
            return restTemplate.postForObject(userUri(path, query), form, JsonResponse.class);
        } catch (RuntimeException ex) {
            log.error("UUMS 请求 {} 失败，异常类型 {}", path, ex.getClass().getSimpleName());
            return null;
        }
    }
    /**
     * 插入reserve4
     * @param password
     * @return
     */
    public JsonResponse insertReserve4(String username,String password){
        Map<String, String> form = identityParams("username", username, null);
        form.put("password", password);
        return postForm("insertReserve4", form);
    }

    /**
     * 向主数据发起新增用户信息请求
     * @param keyword
     * @param keytype
     * @param appcode
     * @param simpleUser
     * @return
     */
    public SimpleUser create(String keyword, IAuthService.KeyType keytype, String appcode, SimpleUser simpleUser){
        String json0=JacksonUtils.obj2json(simpleUser);
        JsonResponse response = postJson("create" + SSO, keywordParams(keyword, keytype, appcode), json0);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        SimpleUser auth = JacksonUtils.json2obj(json, SimpleUser.class);
        return auth;
    }

    /**
     * 向主数据发起新增用户信息请求
     * @param keyword
     * @param keytype
     * @param appcode
     * @param simpleUser
     * @return
     */
    public SimpleUser createNew(String keyword,IAuthService.KeyType keytype,String appcode,SimpleUser simpleUser){
        String json0=JacksonUtils.obj2json(simpleUser);
        Map<String, Object> map = JacksonUtils.json2Type(json0, new TypeReference<Map<String, Object>>() {});
        if (simpleUser != null){
            Set<SimplePosition> simplePositions = simpleUser.getAuthPositions();
            if (CollectionUtil.isNotEmpty(simplePositions)){
                simplePositions.forEach(simplePosition -> {
                    map.put("positionId",simplePosition.getId());
                    map.put("positionIdName",simplePosition.getPositionName());
                });
            }
        }
        JsonResponse response = postJson(SSO_NEW + "create", keywordParams(keyword, keytype, appcode), JacksonUtils.obj2json(map));
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        SimpleUser auth = JacksonUtils.json2obj(json, SimpleUser.class);
        return auth;
    }

    /**
     * 向主数据发起更新用户信息请求
     * @param keyword
     * @param keytype
     * @param appcode
     * @param simpleUser
     * @return
     */
    public SimpleUser update(String keyword,IAuthService.KeyType keytype,String appcode,SimpleUser simpleUser){
        String json0=JacksonUtils.obj2json(simpleUser);
        JsonResponse response = postJson("update" + SSO, keywordParams(keyword, keytype, appcode), json0);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        SimpleUser auth = JacksonUtils.json2obj(json, SimpleUser.class);
        return auth;
    }

    /**
     * 向主数据发起更新用户信息请求
     * @param keyword
     * @param keytype
     * @param appcode
     * @param simpleUser
     * @return
     */
    public SimpleUser updateNew(String keyword,IAuthService.KeyType keytype,String appcode,SimpleUser simpleUser){
        String json0 = JacksonUtils.obj2json(simpleUser);
        Map<String, Object> map = JacksonUtils.json2Type(json0, new TypeReference<Map<String, Object>>() {});
        if (simpleUser != null){
            Set<SimplePosition> simplePositions = simpleUser.getAuthPositions();
            if (CollectionUtil.isNotEmpty(simplePositions)){
                simplePositions.forEach(simplePosition -> {
                    map.put("positionId",simplePosition.getId());
                    map.put("positionIdName",simplePosition.getPositionName());
                });
            }
        }
        JsonResponse response = postJson(SSO_NEW + "update", keywordParams(keyword, keytype, appcode), JacksonUtils.obj2json(map));
        if(response == null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        SimpleUser auth = JacksonUtils.json2obj(json, SimpleUser.class);
        return auth;
    }

    /**
     * 根据id查找
     * @param id
     * @param appcode
     * @return
     */
    public SimpleUser findById(String id, String appcode){
        String username = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(username, appcode);
        form.put("id", String.valueOf(id));
        JsonResponse response = postForm("findById" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        SimpleUser auth = JacksonUtils.json2obj(json, SimpleUser.class);
        return auth;
    }


    /**
     * 单表条件查询并分页
     * @param page
     * @param size
     * @param direction
     * @param properties
     * @param appcode
     * @param sysUserinfoMap
     * @return
     */
    public JsonResponse findAll(int page, int size,String direction,String properties,String appcode, Map sysUserinfoMap ) {
        String username = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(sysUserinfoMap);
        Map<String, String> query = pagedLoginParams(username, appcode, page, size, direction, properties);
        JsonResponse response = postJson("findAll" + SSO, query, json0);
        return response;
    }

    /**
     * 单表条件查询不分页
     * @param appcode
     * @param simpleUserMap
     * @return
     */
    public List<SimpleUser> findAllNoPage(String appcode, Map simpleUserMap ) {
        String username = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(simpleUserMap);
        JsonResponse response = postJson("findAllNoPage" + SSO, loginParams(username, appcode), json0);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        if(!(response.getData() instanceof ArrayList)){
            log.error("--uums接口返回的类型不为ArrayList--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        List<SimpleUser> userList=JacksonUtils.json2Type(json, new TypeReference<List<SimpleUser>>(){});
        return userList;
    }

    /**
     * 当前人查询别的用户的信息
     * @param username
     * @param appcode
     * @return
     */
    public SimpleUser findByUsernameFromCurrent(String username,String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("username", username);
        JsonResponse response = postForm("findByUsername" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        SimpleUser auth = JacksonUtils.json2obj(json, SimpleUser.class);
        return auth;
    }

    /**
     * 根据用户名查询用户信息(BPS专用)
     * @param username
     * @param appcode
     * @return
     */
    public SimpleUser findByUsername(String username,String appcode) throws AuthenticationException {
        Map<String, String> form = loginParams(username, appcode);
        form.put("username", username);
        JsonResponse response = postForm("findByUsername" + SSO, form);
        return simpleUserApiHandle.handRemoteResponse(response, SimpleUser.class);
//        if(response==null){
//            log.error("--response对象为空!--");
//            return null;
//        }
//        else {
//            if(response.getErrcode().equals(JsonResponse.SUCCESS_CODE)){
//                String json = JacksonUtils.obj2json(response.getData());
//                SimpleUser auth = JacksonUtils.json2obj(json, SimpleUser.class);
//                return auth;
//            }
//            else {
//                throw new InternalAuthenticationServiceException(response.getError());
//            }
//        }
    }

    /**
     * 根据部门以及职位查询所有的人的用户名
     * @param loginUser
     * @param orgCode
     * @param positionIds
     * @param appcode
     * @return
     */
    public String findUsernameByOrgAndPosition(String loginUser,String orgCode,String positionIds,String appcode) {
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("orgCode", orgCode);
        form.put("positionIds", positionIds);
        JsonResponse response = postForm("findUsernameByOrgAndPosition" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        return (String ) response.getData();
    }


    /**
     * 根据群组sid查询用户信息并分页
     * @param page
     * @param size
     * @param direction
     * @param properties
     * @param appcode
     * @param groupSid
     * @return
     */
    public JsonResponse findUserByGroup(int page,  int size, String direction,  String properties,String appcode, String groupSid,Map<String,Object> params ){
        String username = SecurityUtils.getCurrentUserName();
        String paramsJsonStr = null;
        if (ObjectUtil.isNotEmpty(params)){
            paramsJsonStr = JacksonUtils.obj2json(params);
        }
        Map<String, String> query = pagedLoginParams(username, appcode, page, size, direction, properties);
        query.put("groupId", groupSid);
        JsonResponse response = postJson("findUserByGroup" + SSO, query, paramsJsonStr);
        return response;
    }


    /**
     * 根据组织orgcode获取用户并分页
     * @param page
     * @param size
     * @param direction
     * @param properties
     * @param appcode
     * @param orgCode
     * @return
     */
    public JsonResponse findUserByOrg(int page,  int size,  String direction,  String properties,String appcode, String orgCode ){
        String username = SecurityUtils.getCurrentUserName();
        Map<String, String> form = pagedLoginParams(username, appcode, page, size, direction, properties);
        form.put("orgCode", orgCode);
        JsonResponse response = postForm("findUserByOrg" + SSO, form);
        return response;
    }


    /**
     * 根据职位名获取用户并分页
     * @param page
     * @param size
     * @param direction
     * @param properties
     * @param appcode
     * @param positionName
     * @return
     */
    public JsonResponse findUserByPosition( int page, int size, String direction, String properties,String appcode, String positionName ){
        String username = SecurityUtils.getCurrentUserName();
        Map<String, String> form = pagedLoginParams(username, appcode, page, size, direction, properties);
        form.put("positionName", positionName);
        JsonResponse response = postForm("findUserByPosition" + SSO, form);
        return response;
    }

    /**
     * 根据职位名获取用户不分页
     * @param appcode
     * @param positionId
     * @return
     */
    public List<SimpleUser> findUserByPositionNoPage( String appcode, String positionId ){
        String username = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(username, appcode);
        form.put("positionId", positionId);
        JsonResponse response = postForm("findUserByPositionNoPage" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        if(!(response.getData() instanceof ArrayList)){
            log.error("--uums接口返回的类型不为ArrayList--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        List<SimpleUser> userList=JacksonUtils.json2Type(json, new TypeReference<List<SimpleUser>>(){});
        return userList;
    }

    /**
     * 根据角色id获取用户但不分页
     * @param roleId
     * @return
     */
    public List<SimpleUser> findUserByRoleNoPage(String roleId ,String appcode){
        String username = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(username, appcode);
        form.put("roleId", String.valueOf(roleId));
        JsonResponse response = postForm("findUserByRoleNoPage" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        if(!(response.getData() instanceof ArrayList)){
            log.error("--uums接口返回的类型不为ArrayList--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        List<SimpleUser> userList=JacksonUtils.json2Type(json, new TypeReference<List<SimpleUser>>(){});
        return userList;
    }

    /**
     * 根据角色id获取用户并分页
     * @param page
     * @param size
     * @param direction
     * @param properties
     * @param appcode
     * @param roleId
     * @return
     */
    public JsonResponse findUserByRole(int page, int size, String direction, String properties,String appcode,String roleId ){
        String username = SecurityUtils.getCurrentUserName();
        Map<String, String> form = pagedLoginParams(username, appcode, page, size, direction, properties);
        form.put("roleId", String.valueOf(roleId));
        JsonResponse response = postForm("findUserByRole" + SSO, form);
        return response;
    }

    /**
     * 根据过滤条件获取决策下的用户
     * @param appcode
     * @param sysAppDecisionmap
     * @return
     */
    public JsonResponse findUserByDecisionNoPage(String appcode,Map sysAppDecisionmap){
        String username = SecurityUtils.getCurrentUserName();
        return findUser(appcode,username,sysAppDecisionmap);
    }

    /**
     * 根据过滤条件获取决策下的用户，无session
     * @param appcode
     * @param sysAppDecisionmap
     * @return
     */
    public JsonResponse findUserByDecisionNoPageNoSession(String appcode,Map sysAppDecisionmap){
        String username =(String )sysAppDecisionmap.get("loginUser");
        return findUser(appcode,username,sysAppDecisionmap);
    }

    /**
     * 根据过滤条件获取决策下的用户
     * @param appcode
     * @param username
     * @param sysAppDecisionmap
     * @return
     */
    private JsonResponse findUser(String appcode,String username,Map sysAppDecisionmap){
        String json0=JacksonUtils.obj2json(sysAppDecisionmap);
        Map<String, String> query = loginParams(username, appcode);
        query.put("username", username);
        JsonResponse response = postJson("findUserByDecisionNoPage" + SSO, query, json0);
        return response;
    }

    /**
     * 根据过滤条件获取决策下的分组用户
     * @param appcode
     * @param sysAppDecisionmap
     * @return
     */
    public JsonResponse findUserByDecisionNoPageGrouping(String appcode,Map sysAppDecisionmap){
        String username = SecurityUtils.getCurrentUserName();
        return findUserGrouping(appcode,username,sysAppDecisionmap);
    }

    /**
     * 根据过滤条件获取决策下的分组用户，无session
     * @param appcode
     * @param sysAppDecisionmap
     * @return
     */
    public JsonResponse findUserByDecisionNoPageNoSessionGrouping(String appcode,Map sysAppDecisionmap){
        String username =(String )sysAppDecisionmap.get("loginUser");
        return findUserGrouping(appcode,username,sysAppDecisionmap);
    }

    /**
     * 根据过滤条件获取决策下的分组用户
     * @param appcode
     * @param username
     * @param sysAppDecisionmap
     * @return
     */
    private JsonResponse findUserGrouping(String appcode,String username,Map sysAppDecisionmap){
        String json0=JacksonUtils.obj2json(sysAppDecisionmap);
        Map<String, String> query = loginParams(username, appcode);
        query.put("username", username);
        JsonResponse response = postJson("findUserByDecisionNoPage" + SSO, query, json0);
       return response;
    }

    /**
     * 根据用户返回用户以及用户的的组织树
     * @param appcode
     * @param username
     * @return
     */
    public JsonResponse findUserByUsernameNoPage(String appcode,String username){
        String loginUser = SecurityUtils.getCurrentUserName();
        return findUserByUsername(appcode, loginUser, username);
    }

    /**
     * 根据用户返回用户以及用户的的组织树，无session
     * @param appcode
     * @param username
     * @return
     */
    public JsonResponse findUserByUsernameNoPageNoSession(String appcode,String loginUser,String username){
        return findUserByUsername(appcode, loginUser, username);
    }

    /**
     * 返回用户以及用户的的组织树
     * @param appcode
     * @param username
     * @return
     */
    private JsonResponse findUserByUsername(String appcode,String loginUser,String username){
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("username", username);
        JsonResponse response = postForm("findUserByUsernameNoPage" + SSO, form);
        return response;
    }

    /**
     * 一层层去查询全部组织和人
     * @param appcode
     * @param orgCode
     * @return
     */
    public List<UserOrgTree> findOneStep(String appcode,String orgCode,Map<String,Object> extraValueMap, String currentUserCode){
        String loginUser;
        if(StringUtils.isEmpty(currentUserCode)) {
            loginUser = SecurityUtils.getCurrentUserName();
        }
        else{
            loginUser = encryptor.decryptForApp(currentUserCode, config.resolveRsaAppcode(appcode));
        }
        String json0=JacksonUtils.obj2json(extraValueMap);
        Map<String, String> query = loginParams(loginUser, appcode);
        if (StringUtils.isNotEmpty(orgCode)) {
            query.put("orgCode", orgCode);
        }
        JsonResponse response = postJson("findOneStep" + SSO, query, json0);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        if(!(response.getData() instanceof ArrayList)){
            log.error("--uums接口返回的类型不为ArrayList--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        List<UserOrgTree> userList=JacksonUtils.json2Type(json, new TypeReference<List<UserOrgTree>>(){});
        return userList;
    }

    /**
     * 根据用户中文姓名以及主数据首先移动号码模糊查询并分页
     * @param appcode
     * @param page
     * @param size
     * @param direction
     * @param properties
     * @param truename
     * @param preferredMobile
     * @return
     */
    public JsonResponse findRoleNameIsARoleDim(int page,int size,String direction,String properties,String appcode,String truename,String username, String preferredMobile,
                                                                          String employeeNumber,String email,String orgCode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, Object> requestMap = Dict.create()
                .set("truename",truename)
                .set("preferredMobile",preferredMobile)
                .set("employeeNumber",employeeNumber)
                .set("email",email)
                .set("orgCode",orgCode)
                .set("username",username);
        Map<String, String> query = pagedLoginParams(loginUser, appcode, page, size, direction, properties);
        JsonResponse response = postJson("findRoleNameIsARoleDim" + SSO, query, JacksonUtils.obj2json(requestMap));
        return response;
    }

    /**
     * 检测用户是否有app的权限
     * 应用向UUMS发送单点请求时使用
     * @param username
     * @param appcode
     * @return
     */
    public Boolean checkUserAccessApp(String username,String appcode) {
       return checkUserAccessAppNoramal(SecurityUtils.getCurrentUserName(),username,appcode);
    }

    /**
     * 检测用户是否有app的权限。当前应用无session时使用，如portal。
     * 门户Portal向应用发送单点请求，应用再向UUMS发送单点请求时使用
     * @param username
     * @param appcode
     * @return
     */
    public Boolean checkUserAccessAppNoSession(String username,String appcode) {
        return checkUserAccessAppNoramal(username,username,appcode);
    }

    private Boolean checkUserAccessAppNoramal(String loginUser, String username, String appcode){
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("username", username);
        form.put("appCode", appcode);
        JsonResponse response = postForm("checkUserAccessApp" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        Boolean auth = JacksonUtils.json2obj(json, Boolean.class);
        return auth;
    }

    /**
     * 查询某个人在某一应用下的全部权限。普通应用使用
     * 应用向UUMS发送单点请求时使用
     * @param appcode
     * @param username
     * @return
     */
    public Set<SimplePermission> findPermissionByAppUser(String username, String appcode) {
        return findPermissionByAppUserNormal(SecurityUtils.getCurrentUserName(), username, appcode);
    }

    /**
     * 查询某个人在某一应用下的全部权限。当前应用无session时使用，如portal
     * 门户Portal向应用发送单点请求，应用再向UUMS发送单点请求时使用
     * @param username
     * @param appcode
     * @return
     */
    public Set<SimplePermission> findPermissionByAppUserNoSession( String username, String appcode) {
        String usernameNew = "";
        if( !StringUtils.isEmpty( username ) ){
            int strNumber = username.length();
            if(strNumber>50){
                usernameNew = encryptor.decryptForApp(username, config.resolveRsaAppcode(appcode));
            }else{
                usernameNew = username;
            }
        }
        return findPermissionByAppUserNormal(usernameNew, usernameNew, appcode);
    }

    private Set<SimplePermission> findPermissionByAppUserNormal(String loginUser, String username, String appcode){
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("username", username);
        form.put("appCode", appcode);
        JsonResponse response = postForm("findPermissionByAppUser" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        if(!(response.getData() instanceof List)){
            log.error("--uums接口返回的类型不为List--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        Set<SimplePermission> permissions=JacksonUtils.json2Type(json, new TypeReference<Set<SimplePermission>>(){});
        return permissions;
    }

    /**
     * 根据关键字查询用户身份信息，当前支持如下：
     * 登录名     username
     * 人员编号   employeeNumber
     * 手机号码   preferredMobile
     * 邮箱       email
     * 可存微信openid openid
     * @param keyword
     * @param keytype
     * @param appcode
     * @return
     */
    public SimpleUser findByKey(String keyword,IAuthService.KeyType keytype,String appcode) {
        JsonResponse response = postForm("findByKey" + SSO, keywordParams(keyword, keytype, appcode));
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        SimpleUser auth = JacksonUtils.json2obj(json, SimpleUser.class);
        return auth;
    }


    /**
     * 根据群组sid查询OA账号，真实姓名及该用户的职位id，职位排序和职位名以及所在组织的displayName
     * @param appcode
     * @param groupSid
     * @return
     */
    public Set<Map<String,Object>> findUserInfoByGroupSidNoPage(String appcode,String groupSid) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("groupSid", groupSid);
        JsonResponse response = postForm("findUserInfoByGroupSidNoPage" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        Set<Map<String,Object>> auth = JacksonUtils.json2Type(json, new TypeReference<Set<Map<String,Object>>>(){});
        return auth;
    }

    /**
     * 修改别人的密码
     * @param username 别人的用户名
     * @param rsaPassword 经过RSA加密的密码
     * @param appcode
     * @return
     */
    public JsonResponse changeUserPassword(String username, String rsaPassword, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("username", username);
        form.put("rsaPassword", rsaPassword);
        JsonResponse response = postForm("changeUserPassword" + SSO, form);
        return response;
    }

    /**
     * 修改我的密码
     * @param oldRsaPassword 经过RSA加密的原始密码
     * @param newRsaPassword 经过RSA加密的新密码
     * @param appcode
     * @return
     */
    public JsonResponse changeMyPassword(String oldRsaPassword, String newRsaPassword, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("oldRsaPassword", oldRsaPassword);
        form.put("newRsaPassword", newRsaPassword);
        JsonResponse response = postForm("changeMyPassword" + SSO, form);
        return response;
    }

    /**
     * 获取一个群组下的所有人，并且对人员进行排序，排序之后获取人员的全部信息。每个人只会给一个最大的组织和职位。
     * @param groupId
     * @param appcode
     * @return
     */
    public JsonResponse findUserByGroupSort(String groupId, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("groupId", groupId);
        JsonResponse response = postForm("findUserByGroupSort" + SSO, form);
        return response;
    }

    /**
     * 获取某一个组织下的组织和人
     * @param orgCode
     * @param appcode
     * @return
     */
    public JsonResponse findAllInfosUnderOrg(String orgCode, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("orgCode", orgCode);
        JsonResponse response = postForm("findAllInfosUnderOrg" + SSO, form);
        return response;
    }

    /**
     * 获取指定组织下的所有组织和人，返回决策项出人结构类型
     * @param orgCodes   逗号分隔
     * @param appcode
     * @return
     */
    public JsonResponse findAllOrgUserByOrgs(String appcode,Map sysAppDecisionmap) {
        String loginUser = SecurityUtils.getCurrentUserName();
        String json0 = JacksonUtils.obj2json(sysAppDecisionmap);
        JsonResponse response = postJson("findAllOrgUserByOrgs" + SSO, loginParams(loginUser, appcode), json0);
        return response;
    }

    /**
     * 获取某一个组织下的全部人，包括下级组织的人
     * @param orgCode
     * @param appcode
     * @return
     */
    public Set<Map<String,Object>> findAllUserByOrgCode(String orgCode, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("orgCode", orgCode);
        JsonResponse response = postForm("findAllUserByOrgCode" + SSO, form);
        if(response==null){
            log.error("--response对象为空!--");
            return null;
        }
        if(!(response.getData() instanceof List)){
            log.error("--uums接口返回的类型不为List--");
            return null;
        }
        String json = JacksonUtils.obj2json(response.getData());
        Set<Map<String,Object>> users=JacksonUtils.json2Type(json, new TypeReference<Set<Map<String,Object>>>(){});
        return users;
    }

    /**
     * 获取某一个组织下的组织和人，合在一起
     * @param orgCode
     * @param appcode
     * @return
     */
    public JsonResponse findAllInfosUnderOrgTogether(String orgCode, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("orgCode", orgCode);
        JsonResponse response = postForm("findAllInfosUnderOrgTogether" + SSO, form);
        return response;
    }

    /**
     * 根据组织（精确）以及用户oa账号、用户名、手机号（模糊）获取用户并分页
     * @param page
     * @param size
     * @param direction
     * @param properties
     * @param appcode
     * @param orgCode
     * @param searchFields
     * @return
     */
    public JsonResponse findUserOrgDim(int page,  int size, String direction,  String properties,String appcode, String orgCode,String searchFields ){
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = pagedLoginParams(loginUser, appcode, page, size, direction, properties);
        form.put("orgCode", orgCode);
        form.put("searchFields", searchFields);
        JsonResponse response = postForm("findUserOrgDim" + SSO, form);
        return response;
    }

    /**
     * 半展出人所在的组织树，除了人所在的组织是展开的，其他都是闭合的
     * @param mapParam
     * @param appcode
     * @return
     */
    public List<UserOrgTree> findUserTreeBz(Map<String,Object> mapParam, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(mapParam);
        JsonResponse response = postJson("findUserTreeBz" + SSO, loginParams(loginUser, appcode), json0);
        return userOrgTreeApiHandle.handRemoteTypeReferenceResponse(response, new TypeReference<List<UserOrgTree>>(){});
    }

    /**
     * 组织查人之根据orgCode获取组织下的人,包含这些人的组织、职务、角色等扩展属性，分页
     * @param mapParam
     * @param appcode
     * @return
     */
    public Map<String,Object> findUserIncludeExtensionByOrgCode(int page,  int size, String direction,  String properties,Map<String,Object> mapParam, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(mapParam);
        Map<String, String> query = pagedLoginParams(loginUser, appcode, page, size, direction, properties);
        JsonResponse response = postJson("findUserIncludeExtensionByOrgCode/paging" + SSO, query, json0);
        return mapUserApiHandlemapUserApiHandle.handRemoteTypeReferenceResponse(response, new TypeReference<Map<String,Object>>(){});
    }

    /**
     * 获取管理层
     * @return
     */
    public JsonResponse findLeaderShip (String appcode ) {
        String loginUser = SecurityUtils.getCurrentUserName();
        JsonResponse response = postForm("findLeaderShip" + SSO, loginParams(loginUser, appcode));
        return response;
    }

    /**
     * 根据corpId和userType出人员
     * @param mapParam
     * @param appcode
     * @return
     */
    public Set<SimpleUser> findUserFromCorpType(Map<String,Object> mapParam, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(mapParam);
        JsonResponse response = postJson("findUserFromCorpType" + SSO, loginParams(loginUser, appcode), json0);
        return setSimpleUserApiHandle.handRemoteTypeReferenceResponse(response, new TypeReference<Set<SimpleUser>>(){});
    }

    /**
     * 根据权限id查询此权限下的用户并分页
     * @param page
     * @param size
     * @param id
     * @param appcode
     * @return
     */
    public JsonResponse findUserFromPerId( int page, int size, String id, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        Map<String, String> form = loginParams(loginUser, appcode);
        form.put("page", String.valueOf(page));
        form.put("size", String.valueOf(size));
        form.put("id", id);
        JsonResponse response = postForm("findUserFromPerId" + SSO, form);
        return response;
    }

    /**
     * 获取分公司管理层和省公司部门领导及管理层
     * @param appcode
     * @return
     */
    public Set<String> findThLeUser(  String appcode) {
        String username = SecurityUtils.getCurrentUserName();
        if(StringUtils.isEmpty( username )){
            username = ApplicationConstants.ADMINISTRATOR;
        }
        JsonResponse response = postForm("findThLeUser" + SSO, loginParams(username, appcode));
        return setStrApiHandle.handRemoteTypeReferenceResponse(response, new TypeReference<Set<String>>(){});
    }

    /**
     * 模糊查询出人所在的组织树
     * @param appcode
     * @return
     */
    public Set<UserOrgTree> findDimUserTree(  Map<String,Object> mapParam, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(mapParam);
        JsonResponse response = postJson("findDimUserTree" + SSO, loginParams(loginUser, appcode), json0);
        return userOrgTreeSetApiHandle.handRemoteTypeReferenceResponse(response, new TypeReference<Set<UserOrgTree>>(){});
    }

    /**
     * 新增组织下的用户通用
     * @param mapParam
     * @param appcode
     * @return
     */
    public JsonResponse insertUserInOrgNormal(  Map<String,Object> mapParam, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(mapParam);
        JsonResponse response = postJson("insertUserInOrgNormal" + SSO, loginParams(loginUser, appcode), json0);
        return response;
    }

    /**
     * 修改组织下的用户通用
     * @param mapParam
     * @param appcode
     * @return
     */
    public JsonResponse updateUserInOrgNormal(  Map<String,Object> mapParam, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(mapParam);
        JsonResponse response = postJson("updateUserInOrgNormal" + SSO, loginParams(loginUser, appcode), json0);
        return response;
    }

    /**
     * 删除组织下的用户通用
     * @param mapParam
     * @param appcode
     * @return
     */
    public JsonResponse deleteUserInOrgNormal(  Map<String,Object> mapParam, String appcode) {
        String loginUser = SecurityUtils.getCurrentUserName();
        String json0=JacksonUtils.obj2json(mapParam);
        JsonResponse response = postJson("deleteUserInOrgNormal" + SSO, loginParams(loginUser, appcode), json0);
        return response;
    }

    /**
     * 获取所有人信息
     * @param appcode
     * @return
     */
    public JsonResponse findAllUsersNoPage(String appcode){
        SimpleUser simpleUser1 = new SimpleUser();
        String json0 = JacksonUtils.obj2json(simpleUser1);
        JsonResponse response = postJson("findAllNoPage" + SSO, loginParams(SSO_AUTH_HADMIN, appcode), json0);
        if(response == null){
            log.error("--response对象为空!--");
            return null;
        }else{
            //循环放入缓存
            String json = JacksonUtils.obj2json(response.getData());
            Iterable<SimpleUser> simpleUsers = JacksonUtils.json2Type(json, new TypeReference<Iterable<SimpleUser>>() {});
            simpleUsers.forEach(simpleUser -> {
                //log.warn("UUMS查询到的人员数据为:【{}】",JacksonUtils.obj2json(simpleUser));
                if (simpleUser != null){
                    IUser user = authUserCacheService.loadCacheUser(simpleUser.getUsername());
                    if (user == null){
                        authUserCacheService.saveOrUpdateCacheUser(simpleUser);
                    }
                }
            });
        }
        return response;
    }

    /**
     * 外部应用获取某一段时间内的主数据用户的变更数据
     * @param startTime
     * @param endTime
     * @return
     */
    public Map<String,Object> CleanUserCacheByFindTimUserInfos(String startTime, String endTime) {
        ReqHeader<Object> reqHeader = ReqHeader.builder().clientCode(config.getAppcode()).clientIp(appRuntimeMaster.getMyHost())
                .clientName(SSO_AUTH_HADMIN).clientLinkman(SSO_AUTH_HADMIN).clientLinkTel(SSO_AUTH_HADMIN).clientLinkEmail(SSO_AUTH_HADMIN)
                .customLinkman(SSO_AUTH_HADMIN).customLinkTel(SSO_AUTH_HADMIN).customLinkEmail(SSO_AUTH_HADMIN).requestTime(new Date())
                .data(ImmutableMap.of("startTime", startTime, "endTime", endTime)).build();
        JsonResponse response = postJson("/anonymous/findTimUserInfos", Collections.emptyMap(), JacksonUtils.obj2json(reqHeader));
        Map<String,Object>  findTimUserInfosMap = mapUserApiHandlemapUserApiHandle.handRemoteTypeReferenceResponse(response, new TypeReference<Map<String,Object>>(){});

        //返回结果前，清理用户缓存
        if(null != findTimUserInfosMap){
            Object details = findTimUserInfosMap.get(UUMS_USER_DETAILS);
            if(null != details){
                List detailList = (List)details;
                for(int i=0; i<detailList.size(); i++) {
                    //不使用对象，避免创建大量对象，增加JVM堆内存
//                        ChangeUserLog userLog = JacksonUtils.json2Type(JacksonUtils.obj2json(((List<?>) details).get(i)), new TypeReference<ChangeUserLog>() {});
//                        authUserCacheService.removeCacheUserAllInformaitions(userLog.getUsername());
//                        RedisUtil.mulDeleteGlobal(userLog.getUsername());

                    //使用原始的MAP处理
                    Map<String, String> userLogMap = (Map<String, String>)((List<?>) details).get(i);
                    Object username = userLogMap.get(UUMS_USER_USERNAME);
                    Assert.notNull(username, "用户账号信息不能为空！");
                    authUserCacheService.removeCacheUserAllInformaitions(username.toString());
                    RedisUtil.mulDeleteGlobal(username.toString());
                }
            }
        }

        return null == findTimUserInfosMap ? Maps.newHashMap() : findTimUserInfosMap ;
    }

    /**
     * 根据菜单ID查询被授权的人员
     * @param permissionId
     * @return
     */
    public JsonResponse queryUserByPermissionId(String permissionId) {
        String username = SecurityUtils.getCurrentUserName();
        JsonResponse response = postForm("queryUserByPermissionId" + SSO, loginParams(username, null),
                Collections.singletonMap("permissionId", permissionId));
        if(response == null){
            log.debug("--response对象为空!--");
            return null;
        }
        return response;
    }
}

