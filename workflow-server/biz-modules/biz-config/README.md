# 后端附加配置

- [overrides.yml](src/main/resources/biz-config/overrides.yml) 存放业务默认值及希望覆盖的平台配置。
- [overrides-production.yml](src/main/resources/biz-config/overrides-production.yml) 存放 `production` profile 下的差异。

`biz-modules` 将 `biz-config` 装入后端启动包。Spring Boot 通过模块自带的加载器读取这些文件，业务模块沿用正常的属性绑定方式。部署可以通过环境变量、命令行或已有的 `spring.config.additional-location` 覆盖这里的默认值。

例如，要将现有单文件上传默认上限调整为 `64MB`，可在 `overrides.yml` 中保留平台使用的环境变量占位符，以便已部署的 `MAX_UPLOAD_FILE_SIZE` 继续生效。

```yaml
spring:
  servlet:
    multipart:
      max-file-size: ${MAX_UPLOAD_FILE_SIZE:64MB}
```

业务专属属性可按业务名组织，例如 `biz.project.*`，由所属业务模块绑定。配置修改随新的后端制品部署生效。
